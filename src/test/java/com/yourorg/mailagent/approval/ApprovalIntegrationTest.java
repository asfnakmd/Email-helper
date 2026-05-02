package com.yourorg.mailagent.approval;

import com.yourorg.mailagent.common.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审批集成测试，§6.7。
 * 模拟邮件到达 WAITING_APPROVAL → 调用 API 审批 → 验证状态正确转移。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("wiremock-test")
class ApprovalIntegrationTest {

    @Autowired private TestRestTemplate restTemplate;
    @Autowired private ApprovalService approvalService;
    @Autowired private ApprovalPolicy approvalPolicy;
    @Autowired private WorkflowInstanceRepository wfRepo;
    @Autowired private EmailRepository emailRepo;
    @Autowired private DraftRepository draftRepo;

    private Email savedEmail;
    private WorkflowInstance savedWf;
    private Draft savedDraft;

    @BeforeEach
    void setUp() {
        // 清理
        wfRepo.deleteAll();
        draftRepo.deleteAll();
        emailRepo.deleteAll();

        savedEmail = new Email();
        savedEmail.setTenantId("tenant-1");
        savedEmail.setMessageId("msg-approval-test-" + System.nanoTime());
        savedEmail.setSenderEmail("external@law-firm.com");
        savedEmail.setRecipientEmail("user@company.com");
        savedEmail.setSubject("Regarding the contract terms");
        savedEmail.setBody("Please review the attached contract and provide feedback.");
        savedEmail.setStatus("WAITING_APPROVAL");
        savedEmail = emailRepo.save(savedEmail);

        savedWf = new WorkflowInstance();
        savedWf.setInstanceId("wf-approval-test-" + System.nanoTime());
        savedWf.setEmailId(savedEmail.getId());
        savedWf.setCurrentState("WAITING_APPROVAL");
        savedWf = wfRepo.save(savedWf);

        // 持久化 Draft
        savedDraft = new Draft();
        savedDraft.setEmailId(savedEmail.getId());
        savedDraft.setContent("Dear sender, we have reviewed the contract...");
        savedDraft.setVersion(1);
        savedDraft = draftRepo.save(savedDraft);
    }

    @Test
    void shouldApproveTaskAndTransitionToApproved() {
        // 创建审批任务
        ApprovalTask task = approvalService.createApprovalTask(savedWf, savedEmail, savedDraft, "tenant-1");
        assertThat(task.getStatus()).isEqualTo("PENDING");
        assertThat(task.getWorkflowInstanceId()).isEqualTo(savedWf.getInstanceId());

        // 调用 approve API
        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/approvals/" + task.getTaskId() + "/approve",
                null, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "APPROVED");

        // 验证数据库状态
        ApprovalTask updated = approvalService.getByTaskId(task.getTaskId());
        assertThat(updated.getStatus()).isEqualTo("APPROVED");
        assertThat(updated.getDecidedAt()).isNotNull();
    }

    @Test
    void shouldRejectTask() {
        ApprovalTask task = approvalService.createApprovalTask(savedWf, savedEmail, savedDraft, "tenant-1");

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/approvals/" + task.getTaskId() + "/reject",
                null, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "REJECTED");
    }

    @Test
    void shouldRequestChangesAndProvideFeedback() {
        ApprovalTask task = approvalService.createApprovalTask(savedWf, savedEmail, savedDraft, "tenant-1");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, String>> entity = new HttpEntity<>(
                Map.of("feedback", "Please be more specific about the contract terms"), headers);

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/approvals/" + task.getTaskId() + "/request-changes",
                entity, Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "CHANGES_REQUESTED");

        ApprovalTask updated = approvalService.getByTaskId(task.getTaskId());
        assertThat(updated.getStatus()).isEqualTo("CHANGES_REQUESTED");
        assertThat(updated.getReason()).contains("specific");
    }

    @Test
    void shouldDetectSensitiveContent() {
        Email sensitive = new Email();
        sensitive.setSubject("Contract Agreement");
        sensitive.setBody("Please sign the contract");

        assertThat(approvalPolicy.requiresApproval(sensitive, true)).isTrue();
        assertThat(approvalPolicy.getApprovalReason(sensitive)).contains("sensitive");
    }

    @Test
    void shouldNotRequireApprovalForNormalEmailInSandbox() {
        Email normal = new Email();
        normal.setSubject("Meeting reminder");
        normal.setBody("Don't forget the 3pm meeting");

        assertThat(approvalPolicy.requiresApproval(normal, true)).isFalse();
    }
}
