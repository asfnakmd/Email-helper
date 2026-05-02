package com.yourorg.mailagent.draft;

import com.yourorg.mailagent.ai.OpenAiClient;
import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.DraftRepository;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.memory.MemoryService;
import com.yourorg.mailagent.memory.MemoryService.MemorySnippet;
import com.yourorg.mailagent.memory.MemoryService.PreferenceProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 草稿生成工作节点。
 * 调用 LLM，融合长期记忆中的用户偏好，生成回复草稿。
 * §6.9：Draft.version 仅表示内容版本号，回流判断基于 Review.loopCount。
 */
@Service
public class DraftGenerationWorker {

    private static final Logger log = LoggerFactory.getLogger(DraftGenerationWorker.class);
    private static final String PROMPT_KEY = "draft";
    private static final String PROMPT_VERSION = "v1";

    private final OpenAiClient openAiClient;
    private final MemoryService memoryService;
    private final DraftRepository draftRepository;
    private final String draftPromptTemplate;

    public DraftGenerationWorker(OpenAiClient openAiClient, MemoryService memoryService,
                                  DraftRepository draftRepository) {
        this.openAiClient = openAiClient;
        this.memoryService = memoryService;
        this.draftRepository = draftRepository;
        this.draftPromptTemplate = loadPromptTemplate();
    }

    /** 生成回复草稿（含记忆融合）。 */
    @Transactional
    public Draft generateDraft(Email email, String category, double confidence,
                                String tenantId, String userId,
                                Draft previousDraft, String correctionFeedback) {
        PreferenceProfile prefs = memoryService.getPreference(tenantId, userId);
        List<MemorySnippet> semantic = memoryService.retrieveSemanticMemory(
                tenantId, email.getSubject());

        String semanticStr = semantic.isEmpty() ? "(no relevant past replies)"
                : semantic.stream()
                        .map(s -> "- [" + String.format("%.2f", s.score()) + "] " + s.text())
                        .collect(Collectors.joining("\n"));

        String extraHint = previousDraft != null
                ? "This is a REVISION. Previous draft was: " + truncate(previousDraft.getContent(), 200)
                        + ". Correction feedback: " + (correctionFeedback != null ? correctionFeedback : "Improve quality")
                : "This is a new draft.";

        String prompt = draftPromptTemplate
                .replace("{{from}}", nvl(email.getSenderEmail()))
                .replace("{{subject}}", nvl(email.getSubject()))
                .replace("{{body}}", nvl(email.getBody()))
                .replace("{{category}}", category)
                .replace("{{confidence}}", String.format("%.2f", confidence))
                .replace("{{tone}}", prefs.tone())
                .replace("{{signature}}", prefs.signature())
                .replace("{{forbiddenTerms}}", prefs.forbiddenTerms())
                .replace("{{semanticMemory}}", semanticStr)
                .replace("{{extraHint}}", extraHint);

        var result = openAiClient.call(PROMPT_KEY, PROMPT_VERSION,
                "You are a professional email drafter. Respond with JSON only.",
                prompt, DraftResult.class, fallbackDraftResult());

        DraftResult draftResult = result.parsedResponse();

        Draft draft = new Draft();
        draft.setEmailId(email.getId());
        draft.setContent(draftResult.body != null ? draftResult.body : draftResult.explanation);
        draft.setTone(draftResult.tone != null ? draftResult.tone : prefs.tone());
        draft.setModel(result.model());
        draft.setVersion(previousDraft != null ? previousDraft.getVersion() + 1 : 1);
        draft.setStatus("DRAFT");

        Draft saved = draftRepository.save(draft);
        log.info("Draft generated: id={} version={} tone={}", saved.getId(), saved.getVersion(), saved.getTone());
        return saved;
    }

    private DraftResult fallbackDraftResult() {
        DraftResult f = new DraftResult();
        f.body = "I'm sorry, I couldn't generate a draft at this time. Please review manually.";
        f.tone = "professional";
        return f;
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    private String nvl(String s) { return s != null ? s : ""; }

    private String loadPromptTemplate() {
        try (var in = getClass().getClassLoader().getResourceAsStream("prompts/draft.st")) {
            if (in == null) return "Draft reply for: {{from}} / {{subject}}";
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load draft.st", e);
        }
    }

    /** LLM 草稿响应结构。 */
    static class DraftResult {
        public String subject;
        public String body;
        public String tone;
        public String explanation;
    }
}
