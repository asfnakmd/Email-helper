package com.yourorg.mailagent.api;

import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.EmailRepository;
import com.yourorg.mailagent.common.model.WorkflowInstance;
import com.yourorg.mailagent.common.model.WorkflowInstanceRepository;
import com.yourorg.mailagent.inbox.MailFetchService;
import com.yourorg.mailagent.workflow.MailAgentWorkflow;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Mail Agent REST API 入口。 */
@RestController
@RequestMapping("/api/v1")
public class MailAgentController {

    private final MailFetchService fetchService;
    private final MailAgentWorkflow workflow;
    private final EmailRepository emailRepository;
    private final WorkflowInstanceRepository wfRepository;

    public MailAgentController(MailFetchService fetchService, MailAgentWorkflow workflow,
                                EmailRepository emailRepository,
                                WorkflowInstanceRepository wfRepository) {
        this.fetchService = fetchService;
        this.workflow = workflow;
        this.emailRepository = emailRepository;
        this.wfRepository = wfRepository;
    }

    /** 手动触发邮件拉取（§7.6：提供全量初始化接口）。 */
    @PostMapping("/inbox/sync")
    public ResponseEntity<Map<String, Object>> syncInbox() {
        List<Email> unread = fetchService.fetchUnreadEmails(20);
        int ingested = 0;
        for (Email email : unread) {
            boolean exists = emailRepository
                    .findByTenantIdAndMessageId("default", email.getMessageId())
                    .isPresent();
            if (exists) continue;
            email.setTenantId("default");
            Email saved = emailRepository.save(email);
            workflow.startWorkflow(saved);
            ingested++;
        }
        return ResponseEntity.ok(Map.of("fetched", unread.size(), "ingested", ingested));
    }

    /** 根据 instanceId 查询工作流状态。 */
    @GetMapping("/workflows/{instanceId}")
    public ResponseEntity<?> getWorkflowStatus(@PathVariable String instanceId) {
        return wfRepository.findByInstanceId(instanceId)
                .map(wf -> ResponseEntity.ok(Map.of(
                        "instanceId", wf.getInstanceId(),
                        "emailId", wf.getEmailId(),
                        "currentState", wf.getCurrentState(),
                        "retryCount", wf.getRetryCount(),
                        "loopCount", wf.getLoopCount(),
                        "updatedAt", wf.getUpdatedAt() != null ? wf.getUpdatedAt().toString() : null
                )))
                .orElse(ResponseEntity.notFound().build());
    }

    /** 列出最近的工作流实例。 */
    @GetMapping("/workflows")
    public ResponseEntity<List<Map<String, Object>>> listWorkflows() {
        List<Map<String, Object>> list = wfRepository.findAll().stream()
                .map(wf -> Map.<String, Object>of(
                        "instanceId", wf.getInstanceId(),
                        "emailId", wf.getEmailId(),
                        "currentState", wf.getCurrentState()
                ))
                .toList();
        return ResponseEntity.ok(list);
    }

    /** 查询邮件详情。 */
    @GetMapping("/emails/{emailId}")
    public ResponseEntity<?> getEmail(@PathVariable Long emailId) {
        return emailRepository.findById(emailId)
                .map(e -> ResponseEntity.ok(Map.of(
                        "id", e.getId(),
                        "messageId", e.getMessageId(),
                        "senderEmail", e.getSenderEmail(),
                        "subject", e.getSubject(),
                        "status", e.getStatus(),
                        "receivedAt", e.getReceivedAt() != null ? e.getReceivedAt().toString() : null
                )))
                .orElse(ResponseEntity.notFound().build());
    }
}
