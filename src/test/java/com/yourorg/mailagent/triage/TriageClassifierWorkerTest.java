package com.yourorg.mailagent.triage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.yourorg.mailagent.common.model.Email;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("wiremock-test")
class TriageClassifierWorkerTest {

    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static WireMockServer wireMockServer;

    @Autowired
    private TriageClassifierWorker worker;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        registry.add("mail.agent.openai.base-url", () -> "http://localhost:" + wireMockServer.port());
    }

    @AfterAll
    static void tearDown() {
        if (wireMockServer != null) wireMockServer.stop();
    }

    @BeforeEach
    void reset() {
        wireMockServer.resetAll();
    }

    @Test
    void shouldClassifyEmailSuccessfully() throws Exception {
        // Sequence: classification → judge (2 calls)
        stubSequence(
                llmResponse("{\"category\":\"REPLY_REQUIRED\",\"confidence\":0.95,\"reasoning\":\"Direct question\"}"),
                llmResponse("{\"score\":0.95,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Correct\"}")
        );

        Email email = buildEmail("alice@example.com", "Meeting tomorrow?", "Hi, are you free tomorrow?");
        ClassificationResult result = worker.classify(email);

        assertThat(result.getCategory()).isEqualTo("REPLY_REQUIRED");
        assertThat(result.getConfidence()).isGreaterThan(0.9);
        assertThat(result.isAfterRetry()).isFalse();
    }

    @Test
    void shouldTriggerSelfCorrectionWhenJudgeScoreLow() throws Exception {
        // 分类 → judge低分 → 自纠错分类 → judge高分 (4 calls)
        stubSequence(
                llmResponse("{\"category\":\"NOTIFICATION\",\"confidence\":0.90,\"reasoning\":\"Looks automated\"}"),
                llmResponse("{\"score\":0.60,\"correct\":false,\"suggestedCategory\":\"REPLY_REQUIRED\",\"feedback\":\"Needs reply\"}"),
                llmResponse("{\"category\":\"REPLY_REQUIRED\",\"confidence\":0.92,\"reasoning\":\"Direct question from person\"}"),
                llmResponse("{\"score\":0.93,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Corrected\"}")
        );

        Email email = buildEmail("boss@company.com", "Urgent: Q2 report?", "Can you send me the Q2 report by EOD?");
        ClassificationResult result = worker.classify(email);

        assertThat(result.getCategory()).isEqualTo("REPLY_REQUIRED");
        assertThat(result.isAfterRetry()).isTrue();
        wireMockServer.verify(4, postRequestedFor(urlEqualTo("/v1/chat/completions")));
    }

    @Test
    void shouldFallbackOnInvalidJsonResponse() throws Exception {
        // 分类返回非法JSON → 解析失败用fallback → judge给高分避免自纠错
        stubSequence(
                llmResponse("This is not valid JSON at all, the category should be SPAM I think"),
                llmResponse("{\"score\":0.95,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Fallback acceptable\"}")
        );

        Email email = buildEmail("spammer@fake.com", "BUY NOW!!!", "Cheap watches 90% off!!!");
        ClassificationResult result = worker.classify(email);

        assertThat(result.getCategory()).isEqualTo("NOTIFICATION");
        assertThat(result.getConfidence()).isEqualTo(0.3);
        assertThat(result.getReasoning()).contains("Fallback");
    }

    @Test
    void shouldClassifySpamCorrectly() throws Exception {
        stubSequence(
                llmResponse("{\"category\":\"SPAM\",\"confidence\":0.98,\"reasoning\":\"Unsolicited marketing\"}"),
                llmResponse("{\"score\":0.97,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Clearly spam\"}")
        );

        Email email = buildEmail("marketing@deals.com", "WIN A FREE IPHONE", "Click here to claim your prize!!!");
        ClassificationResult result = worker.classify(email);

        assertThat(result.getCategory()).isEqualTo("SPAM");
        assertThat(result.getConfidence()).isGreaterThan(0.9);
    }

    // --- helpers ---

    /** Register a sequence of LLM responses for /v1/chat/completions using WireMock scenarios. */
    private void stubSequence(String... responseBodies) throws Exception {
        for (int i = 0; i < responseBodies.length; i++) {
            String state = i == 0 ? Scenario.STARTED : "step-" + (i - 1);
            String nextState = "step-" + i;
            wireMockServer.stubFor(post(urlEqualTo("/v1/chat/completions"))
                    .inScenario("llm-sequence")
                    .whenScenarioStateIs(state)
                    .willReturn(aResponse()
                            .withHeader("Content-Type", "application/json")
                            .withBody(responseBodies[i]))
                    .willSetStateTo(nextState));
        }
    }

    /** Build a full OpenAI chat completion response JSON with the given content. */
    private String llmResponse(String content) throws Exception {
        Map<String, Object> body = Map.of(
                "id", "chatcmpl-test-" + System.nanoTime(),
                "object", "chat.completion",
                "model", "gpt-4o",
                "choices", List.of(Map.of(
                        "index", 0,
                        "message", Map.of("role", "assistant", "content", content),
                        "finish_reason", "stop"
                )),
                "usage", Map.of("prompt_tokens", 50, "completion_tokens", 30, "total_tokens", 80)
        );
        return objectMapper.writeValueAsString(body);
    }

    private Email buildEmail(String from, String subject, String body) {
        Email email = new Email();
        email.setSenderEmail(from);
        email.setSubject(subject);
        email.setBody(body);
        return email;
    }
}
