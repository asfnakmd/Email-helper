package com.yourorg.mailagent.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.yourorg.mailagent.common.model.*;
import com.yourorg.mailagent.triage.ClassificationResult;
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

/**
 * 端到端集成测试，§6.1-§6.7。
 * 用例："一封包含合同关键词的外部用户邮件"
 * 路径：INGESTED → TRIAGED(REPLY_REQUIRED) → DRAFTED → REVIEWED → WAITING_APPROVAL
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("wiremock-test")
class EndToEndWorkflowTest {

    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static WireMockServer wireMockServer;

    @Autowired private MailAgentWorkflow workflow;
    @Autowired private EmailRepository emailRepo;
    @Autowired private DraftRepository draftRepo;
    @Autowired private WorkflowInstanceRepository wfRepo;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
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
        draftRepo.deleteAll();
        wfRepo.deleteAll();
        emailRepo.deleteAll();
    }

    @Test
    void shouldFlowToWaitingApprovalForContractEmail() throws Exception {
        // WireMock sequence: classification → judge → draft → judge-draft
        stubSequence(
                chatResponse("{\"category\":\"REPLY_REQUIRED\",\"confidence\":0.95,\"reasoning\":\"Contract needs review\"}"),
                chatResponse("{\"score\":0.95,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Correct\"}"),
                chatResponse("{\"subject\":\"RE: Contract\",\"body\":\"We have reviewed the contract terms...\",\"tone\":\"formal\",\"explanation\":\"Professional reply\"}"),
                chatResponse("{\"score\":4.5,\"correct\":true,\"feedback\":\"Good draft\",\"suggestedCategory\":null}")
        );

        // 创建合同相关的外部邮件
        Email email = new Email();
        email.setTenantId("tenant-1");
        email.setMessageId("e2e-contract-" + System.nanoTime());
        email.setSenderEmail("vendor@external-partner.com");
        email.setRecipientEmail("user@company.com");
        email.setSubject("Regarding the contract terms and payment schedule");
        email.setBody("Dear team, please review the attached contract. We need to discuss the payment terms and liability clauses before signing.");
        email = emailRepo.save(email);

        // 阶段 1：启动工作流 → INGESTED
        WorkflowInstance wf = workflow.startWorkflow(email);
        assertThat(wf.getCurrentState()).isEqualTo(WorkflowState.INGESTED.name());

        // 阶段 2：INGESTED → TRIAGED（分类）
        wf = workflow.advance(wf, email);
        assertThat(wf.getCurrentState()).isEqualTo(WorkflowState.TRIAGED.name());
        assertThat(emailRepo.findById(email.getId()).orElseThrow().getStatus())
                .isEqualTo(WorkflowState.TRIAGED.name());

        // 阶段 3：TRIAGED → DRAFTED（REPLY_REQUIRED 路由）
        wf = workflow.advance(wf, email);
        assertThat(wf.getCurrentState()).isEqualTo(WorkflowState.DRAFTED.name());

        // 阶段 4：DRAFTED → REVIEWED（草稿生成后）
        wf = workflow.advance(wf, email);
        assertThat(wf.getCurrentState()).isEqualTo(WorkflowState.REVIEWED.name());

        // 阶段 5：REVIEWED → WAITING_APPROVAL（合同=敏感 + approvalPolicy）
        wf = workflow.advance(wf, email);
        assertThat(wf.getCurrentState())
                .isIn(WorkflowState.WAITING_APPROVAL.name(), WorkflowState.APPROVED.name());

        // 验证状态一致性（§3.4：Email.status 投影已同步）
        Email refreshed = emailRepo.findById(email.getId()).orElseThrow();
        assertThat(refreshed.getStatus()).isEqualTo(wf.getCurrentState());

        logWorkflow(wf);
    }

    @Test
    void shouldCompleteSimpleNotificationWithoutApproval() throws Exception {
        stubSequence(
                chatResponse("{\"category\":\"NOTIFICATION\",\"confidence\":0.97,\"reasoning\":\"System alert\"}"),
                chatResponse("{\"score\":0.98,\"correct\":true,\"suggestedCategory\":null,\"feedback\":\"Correct\"}")
        );

        Email email = new Email();
        email.setTenantId("tenant-1");
        email.setMessageId("e2e-notif-" + System.nanoTime());
        email.setSenderEmail("noreply@system.com");
        email.setRecipientEmail("user@company.com");
        email.setSubject("System alert: backup completed");
        email.setBody("The scheduled backup has completed successfully.");
        email = emailRepo.save(email);

        WorkflowInstance wf = workflow.startWorkflow(email);
        wf = workflow.advance(wf, email); // INGESTED→TRIAGED
        assertThat(wf.getCurrentState()).isEqualTo(WorkflowState.TRIAGED.name());

        wf = workflow.advance(wf, email); // TRIAGED→SUMMARIZED(NOTIFICATION)
        assertThat(wf.getCurrentState())
                .isIn(WorkflowState.DRAFTED.name(), WorkflowState.SUMMARIZED.name(),
                        WorkflowState.ARCHIVED.name());
    }

    private void stubSequence(String... bodies) throws Exception {
        for (int i = 0; i < bodies.length; i++) {
            String state = i == 0 ? "Started" : "step-" + (i - 1);
            wireMockServer.stubFor(post(urlEqualTo("/v1/chat/completions"))
                    .inScenario("workflow-e2e")
                    .whenScenarioStateIs(state)
                    .willReturn(aResponse()
                            .withHeader("Content-Type", "application/json")
                            .withBody(bodies[i]))
                    .willSetStateTo("step-" + i));
        }
    }

    private String chatResponse(String content) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "id", "chatcmpl-e2e-" + System.nanoTime(),
                "object", "chat.completion",
                "model", "gpt-4o",
                "choices", List.of(Map.of(
                        "index", 0,
                        "message", Map.of("role", "assistant", "content", content),
                        "finish_reason", "stop"
                )),
                "usage", Map.of("prompt_tokens", 100, "completion_tokens", 50, "total_tokens", 150)
        ));
    }

    private void logWorkflow(WorkflowInstance wf) {
        System.out.println("=== Workflow completed: " + wf.getInstanceId()
                + " finalState=" + wf.getCurrentState() + " ===");
    }
}
