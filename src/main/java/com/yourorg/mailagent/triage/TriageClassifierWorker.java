package com.yourorg.mailagent.triage;

import com.yourorg.mailagent.ai.OpenAiClient;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.judge.JudgeResult;
import com.yourorg.mailagent.judge.LlmJudgeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 邮件分拣工作节点。
 * 调用 LLM 进行少样本分类 -> LLM-as-Judge 二次评估 -> 低分触发自纠错回流（§6.3）。
 * 自纠错：Judge 评分 < 阈值 → 增强 Prompt 重新调用 LLM，最大回流 2 次。
 */
@Service
public class TriageClassifierWorker {

    private static final Logger log = LoggerFactory.getLogger(TriageClassifierWorker.class);
    private static final String PROMPT_KEY = "classification";
    private static final String PROMPT_VERSION = "v1";

    /** Judge 评分低于此阈值时触发自纠错（§6.3 可配置）。 */
    static final double JUDGE_CORRECTION_THRESHOLD = 0.9;
    /** 最大自纠错重试次数（§6.3，默认 2）。 */
    private static final int MAX_RETRY_COUNT = 2;

    private final OpenAiClient openAiClient;
    private final LlmJudgeService judgeService;
    private final String classificationPromptTemplate;

    public TriageClassifierWorker(OpenAiClient openAiClient, LlmJudgeService judgeService) {
        this.openAiClient = openAiClient;
        this.judgeService = judgeService;
        this.classificationPromptTemplate = loadPromptTemplate();
    }

    /** 对一封邮件执行分类（含自纠错回路）。 */
    public ClassificationResult classify(Email email) {
        // 第一轮分类
        ClassificationResult result = callLlm(email, false);

        // 自纠错回路
        for (int retry = 0; retry < MAX_RETRY_COUNT; retry++) {
            JudgeResult judge = judgeService.evaluate(email,
                    result.getCategory(), result.getConfidence(), result.getReasoning());

            if (judge.getScore() >= JUDGE_CORRECTION_THRESHOLD) {
                log.info("Classification passed judge: score={} category={}", judge.getScore(), result.getCategory());
                break;
            }

            log.warn("Judge score {} below threshold {}, triggering self-correction (retry {}/{})",
                    judge.getScore(), JUDGE_CORRECTION_THRESHOLD, retry + 1, MAX_RETRY_COUNT);

            // 增强 Prompt：附加 Judge 反馈
            ClassificationResult corrected = callLlmWithFeedback(email, judge);
            corrected.setAfterRetry(true);
            result = corrected;
        }

        return result;
    }

    private ClassificationResult callLlm(Email email, boolean enhanced) {
        String prompt = buildPrompt(email, enhanced ? getEnhancedSystemPrompt() : null);
        var llmResult = openAiClient.call(PROMPT_KEY, PROMPT_VERSION,
                "You are an expert email classifier. Respond with JSON only.",
                prompt, ClassificationResult.class, fallbackResult());

        ClassificationResult result = llmResult.parsedResponse();
        result.setTraceId(llmResult.traceId());

        log.info("Classification: category={} confidence={} reasoning={}",
                result.getCategory(), result.getConfidence(), result.getReasoning());
        return result;
    }

    private ClassificationResult callLlmWithFeedback(Email email, JudgeResult judge) {
        String feedback = String.format(
                "Previous classification was scored %.2f by quality evaluator. Feedback: %s. "
                        + "Please re-evaluate more carefully and provide a better classification.",
                judge.getScore(), judge.getFeedback());
        String prompt = buildPrompt(email, feedback);
        var llmResult = openAiClient.call(PROMPT_KEY, PROMPT_VERSION + "-corrected",
                feedback, prompt, ClassificationResult.class, fallbackResult());

        ClassificationResult result = llmResult.parsedResponse();
        result.setTraceId(llmResult.traceId());
        result.setAfterRetry(true);
        return result;
    }

    private String buildPrompt(Email email, String extraSystemHint) {
        String prompt = classificationPromptTemplate
                .replace("{{from}}", nvl(email.getSenderEmail()))
                .replace("{{subject}}", nvl(email.getSubject()))
                .replace("{{body}}", nvl(email.getBody()));

        if (extraSystemHint != null && !extraSystemHint.isBlank()) {
            prompt += "\n\n[Additional guidance]\n" + extraSystemHint;
        }
        return prompt;
    }

    private String getEnhancedSystemPrompt() {
        return "Pay extra attention to the sender's intent. If unsure, prefer REPLY_REQUIRED.";
    }

    /** 降级策略（§7.3）：当 LLM 返回不可解析内容时，返回默认低置信度结果。 */
    private ClassificationResult fallbackResult() {
        ClassificationResult fallback = new ClassificationResult();
        fallback.setCategory("NOTIFICATION");
        fallback.setConfidence(0.3);
        fallback.setReasoning("Fallback: unable to parse LLM response");
        return fallback;
    }

    private String nvl(String s) { return s != null ? s : ""; }

    private String loadPromptTemplate() {
        try (var in = getClass().getClassLoader().getResourceAsStream("prompts/classification.st")) {
            if (in == null) return "Classify: {{from}} / {{subject}} / {{body}}";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load classification.st", e);
        }
    }
}
