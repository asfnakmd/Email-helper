package com.yourorg.mailagent.review;

import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.Review;
import com.yourorg.mailagent.common.model.ReviewRepository;
import com.yourorg.mailagent.judge.JudgeResult;
import com.yourorg.mailagent.judge.LlmJudgeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReviewWorkerTest {

    @Mock private LlmJudgeService judgeService;
    @Mock private ReviewRepository reviewRepository;
    @InjectMocks private ReviewWorker reviewWorker;

    @Test
    void shouldPassWhenScoreAboveThreshold() {
        JudgeResult judge = judgeWithScore(4.5);
        when(judgeService.evaluateDraft(any(), any())).thenReturn(judge);

        ReviewWorker.ReviewResult result = reviewWorker.review(
                buildEmail(), buildDraft(1L), 0);

        assertThat(result.passed()).isTrue();
        assertThat(result.needsRetry()).isFalse();
        assertThat(result.needsHumanReview()).isFalse();

        ArgumentCaptor<Review> captor = ArgumentCaptor.forClass(Review.class);
        verify(reviewRepository).save(captor.capture());
        assertThat(captor.getValue().getScore()).isEqualTo(4.5);
        assertThat(captor.getValue().getVerdict()).isEqualTo("PASS");
    }

    @Test
    void shouldRetryWhenScoreBelowThresholdAndLoopNotExceeded() {
        JudgeResult judge = judgeWithScore(3.0);
        when(judgeService.evaluateDraft(any(), any())).thenReturn(judge);

        ReviewWorker.ReviewResult result = reviewWorker.review(
                buildEmail(), buildDraft(1L), 0);

        assertThat(result.passed()).isFalse();
        assertThat(result.needsRetry()).isTrue();
        assertThat(result.needsHumanReview()).isFalse();

        verify(reviewRepository).save(any());
    }

    @Test
    void shouldRedirectToHumanReviewWhenMaxLoopReached() {
        JudgeResult judge = judgeWithScore(3.5);
        when(judgeService.evaluateDraft(any(), any())).thenReturn(judge);

        ReviewWorker.ReviewResult result = reviewWorker.review(
                buildEmail(), buildDraft(2L), ReviewWorker.MAX_LOOP_COUNT);

        assertThat(result.passed()).isFalse();
        assertThat(result.needsRetry()).isFalse();
        assertThat(result.needsHumanReview()).isTrue();
    }

    @Test
    void shouldHandleJudgeServiceExceptionGracefully() {
        when(judgeService.evaluateDraft(any(), any()))
                .thenThrow(new RuntimeException("LLM timeout"));

        ReviewWorker.ReviewResult result = reviewWorker.review(
                buildEmail(), buildDraft(1L), 0);

        assertThat(result.passed()).isFalse();
        assertThat(result.needsRetry()).isTrue(); // loopCount=0 < MAX

        verify(reviewRepository).save(any());
    }

    @Test
    void shouldRedirectToHumanReviewWhenExceptionAndMaxLoopReached() {
        when(judgeService.evaluateDraft(any(), any()))
                .thenThrow(new RuntimeException("LLM timeout"));

        ReviewWorker.ReviewResult result = reviewWorker.review(
                buildEmail(), buildDraft(3L), ReviewWorker.MAX_LOOP_COUNT);

        assertThat(result.needsHumanReview()).isTrue();
    }

    // --- helpers ---

    private JudgeResult judgeWithScore(double score) {
        JudgeResult j = new JudgeResult();
        j.setScore(score);
        j.setCorrect(score >= ReviewWorker.REVIEW_THRESHOLD);
        j.setFeedback(score >= 4.2 ? "Good draft" : "Needs improvement");
        return j;
    }

    private Email buildEmail() {
        Email e = new Email();
        e.setSenderEmail("sender@test.com");
        e.setSubject("Test Subject");
        e.setBody("Test body");
        return e;
    }

    private Draft buildDraft(Long id) {
        Draft d = new Draft();
        d.setId(id);
        d.setContent("Draft reply content");
        d.setVersion(1);
        return d;
    }
}
