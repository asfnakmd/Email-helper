package com.yourorg.mailagent.judge;

import com.yourorg.mailagent.ai.OpenAiClient;
import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.Email;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** LLM-as-Judge 评估器，§10.1（分类）+ §10.2（回复质量）。 */
@Service
public class LlmJudgeService {

    private static final Logger log = LoggerFactory.getLogger(LlmJudgeService.class);
    private static final String PROMPT_KEY = "judge";
    private static final String PROMPT_VERSION = "v1";

    private final OpenAiClient openAiClient;
    private final String judgePromptTemplate;

    public LlmJudgeService(OpenAiClient openAiClient) {
        this.openAiClient = openAiClient;
        this.judgePromptTemplate = loadPromptTemplate();
    }

    /** §10.2：评估草稿回复质量（1-5 分制）。维度：相关性、礼貌性、可执行性、事实一致性。 */
    public JudgeResult evaluateDraft(Email email, Draft draft) {
        String draftSnippet = draft.getContent() != null
                ? draft.getContent().substring(0, Math.min(500, draft.getContent().length())) : "(empty)";

        String prompt = String.format("""
                Evaluate the quality of an AI-generated draft reply on a 1-5 scale:

                Original Email:
                From: %s
                Subject: %s

                Draft Reply:
                %s

                Score each dimension 1 (worst) to 5 (best):
                1. Relevance: Does the draft directly address the sender's questions?
                2. Politeness: Is the tone appropriate and courteous?
                3. Actionability: Can the recipient act on this reply?
                4. Factual Consistency: Does the draft contain any fabricated information?

                Give an overall score (average of 4 dimensions).
                Respond with JSON only:
                {"score": 1.0-5.0, "correct": true|false, "feedback": "detailed evaluation", "suggestedCategory": null}
                """,
                nvl(email.getSenderEmail()), nvl(email.getSubject()), draftSnippet);

        var result = openAiClient.call(PROMPT_KEY + "-draft", PROMPT_VERSION,
                "You are an expert email quality evaluator. Respond with JSON only.",
                prompt, JudgeResult.class, fallbackDraftResult());

        JudgeResult judge = result.parsedResponse();
        judge.setTraceId(result.traceId());
        log.info("Draft judge: score={} passed={} feedback={}", judge.getScore(),
                judge.getScore() >= 4.2, judge.getFeedback());
        return judge;
    }

    private JudgeResult fallbackDraftResult() {
        JudgeResult f = new JudgeResult();
        f.setScore(3.0);
        f.setCorrect(false);
        f.setFeedback("Failed to evaluate draft automatically");
        return f;
    }

    public JudgeResult evaluate(Email email, String category, double confidence, String reasoning) {
        String safeCategory = category != null ? category : "UNKNOWN";
        String safeReasoning = reasoning != null ? reasoning : "";
        String prompt = judgePromptTemplate
                .replace("{{from}}", nvl(email.getSenderEmail()))
                .replace("{{subject}}", nvl(email.getSubject()))
                .replace("{{bodySnippet}}", snippet(email.getBody()))
                .replace("{{category}}", safeCategory)
                .replace("{{confidence}}", String.format("%.2f", confidence))
                .replace("{{reasoning}}", safeReasoning);

        var result = openAiClient.call(PROMPT_KEY, PROMPT_VERSION,
                "You are an expert email classification evaluator. Respond with JSON only.",
                prompt, JudgeResult.class, fallbackResult());

        JudgeResult judge = result.parsedResponse();
        judge.setTraceId(result.traceId());
        log.info("Judge score={} correct={} feedback={}", judge.getScore(), judge.isCorrect(), judge.getFeedback());
        return judge;
    }

    private JudgeResult fallbackResult() {
        JudgeResult f = new JudgeResult();
        f.setScore(0.5);
        f.setCorrect(false);
        f.setFeedback("Failed to parse judge response");
        return f;
    }

    private String snippet(String body) {
        if (body == null || body.isBlank()) return "(empty)";
        return body.length() > 500 ? body.substring(0, 500) + "..." : body;
    }

    private String nvl(String s) { return s != null ? s : ""; }

    private String loadPromptTemplate() {
        try (var in = getClass().getClassLoader().getResourceAsStream("prompts/judge.st")) {
            if (in == null) return "Evaluate: {{from}} / {{subject}} / {{category}}";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load judge.st", e);
        }
    }
}
