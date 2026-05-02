package com.yourorg.mailagent.review;

import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.Review;
import com.yourorg.mailagent.common.model.ReviewRepository;
import com.yourorg.mailagent.judge.LlmJudgeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 草稿评审工作节点。
 * 调用 JudgeService 评估草稿质量（§10.2，1-5 分制），低于阈值触发回流。
 * §6.9：回流判断基于 loopCount，不基于 Draft.version。
 */
@Service
public class ReviewWorker {

    private static final Logger log = LoggerFactory.getLogger(ReviewWorker.class);

    /** §10.2 门槛：综合评分 >= 4.2/5 */
    static final double REVIEW_THRESHOLD = 4.2;
    /** §6.3：最大回流次数默认 2 */
    static final int MAX_LOOP_COUNT = 2;

    private final LlmJudgeService judgeService;
    private final ReviewRepository reviewRepository;

    public ReviewWorker(LlmJudgeService judgeService, ReviewRepository reviewRepository) {
        this.judgeService = judgeService;
        this.reviewRepository = reviewRepository;
    }

    /**
     * 评审草稿质量。
     * @param email 原始邮件
     * @param draft 待评审草稿
     * @param loopCount 当前回流轮次
     * @return ReviewResult 包含评审结论和是否需要回流
     */
    @Transactional
    public ReviewResult review(Email email, Draft draft, int loopCount) {
        // 构建评审 prompt：评估 draft 对 email 的回复质量
        Review review = new Review();
        review.setDraftId(draft.getId());
        review.setLoopCount(loopCount);

        try {
            // 使用 JudgeService 评估草稿质量（相关性、礼貌性、可执行性、事实一致性）
            var judgeResult = judgeService.evaluateDraft(email, draft);

            review.setScore(judgeResult.getScore());
            review.setVerdict(judgeResult.isCorrect() ? "PASS" : "FAIL");
            review.setFeedback(judgeResult.getFeedback());
            reviewRepository.save(review);

            log.info("Draft review: draftId={} score={} verdict={} loopCount={}",
                    draft.getId(), judgeResult.getScore(), review.getVerdict(), loopCount);

            if (judgeResult.getScore() >= REVIEW_THRESHOLD) {
                return ReviewResult.pass(judgeResult.getScore(), review);
            }

            if (loopCount >= MAX_LOOP_COUNT) {
                log.warn("Draft exceeded max loop count ({}), routing to NEEDS_HUMAN_REVIEW", MAX_LOOP_COUNT);
                return ReviewResult.needsHumanReview(judgeResult.getScore(), review);
            }

            return ReviewResult.retry(judgeResult.getScore(), review, judgeResult.getFeedback());

        } catch (Exception e) {
            log.error("Draft review failed: {}", e.getMessage());
            review.setScore(0.0);
            review.setVerdict("ERROR");
            review.setFeedback("Review system error: " + e.getMessage());
            reviewRepository.save(review);

            if (loopCount >= MAX_LOOP_COUNT) {
                return ReviewResult.needsHumanReview(0.0, review);
            }
            return ReviewResult.retry(0.0, review, "Review failed, retrying");
        }
    }

    /** 评审结果。 */
    public record ReviewResult(
            double score,
            Review review,
            boolean passed,
            boolean needsRetry,
            boolean needsHumanReview,
            String feedback) {

        public static ReviewResult pass(double score, Review review) {
            return new ReviewResult(score, review, true, false, false, null);
        }

        public static ReviewResult retry(double score, Review review, String feedback) {
            return new ReviewResult(score, review, false, true, false, feedback);
        }

        public static ReviewResult needsHumanReview(double score, Review review) {
            return new ReviewResult(score, review, false, false, true, null);
        }
    }
}
