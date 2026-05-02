package com.yourorg.mailagent.api;

import com.yourorg.mailagent.approval.ApprovalService;
import com.yourorg.mailagent.common.model.ApprovalTask;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.EmailRepository;
import com.yourorg.mailagent.common.model.WorkflowInstance;
import com.yourorg.mailagent.send.SendEmailWorker;
import com.yourorg.mailagent.workflow.MailAgentWorkflow;
import com.yourorg.mailagent.workflow.WorkflowEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 审批 REST API，§6.7。端点触发状态机恢复（§6.7：仅可由审批事件恢复）。 */
@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private static final Logger log = LoggerFactory.getLogger(ApprovalController.class);

    private final ApprovalService approvalService;
    private final MailAgentWorkflow workflow;
    private final EmailRepository emailRepo;
    private final SendEmailWorker sendEmailWorker;

    public ApprovalController(ApprovalService approvalService, MailAgentWorkflow workflow,
                               EmailRepository emailRepo, SendEmailWorker sendEmailWorker) {
        this.approvalService = approvalService;
        this.workflow = workflow;
        this.emailRepo = emailRepo;
        this.sendEmailWorker = sendEmailWorker;
    }

    @GetMapping("/pending")
    public ResponseEntity<List<ApprovalTask>> getPending() {
        return ResponseEntity.ok(approvalService.getPendingTasks());
    }

    /** 审批通过 → APPROVED → SENT → 发送邮件 */
    @PostMapping("/{taskId}/approve")
    public ResponseEntity<Map<String, Object>> approve(@PathVariable String taskId) {
        ApprovalTask task = approvalService.approve(taskId);

        // §6.7：触发状态机恢复
        WorkflowInstance wf = workflow.loadInstance(task.getWorkflowInstanceId()).orElse(null);
        if (wf != null) {
            Email email = emailRepo.findById(wf.getEmailId()).orElse(null);
            if (email != null) {
                wf = workflow.resumeAfterApproval(wf, email, WorkflowEvent.APPROVAL_APPROVED, null);
                // APPROVED → SENT 后触发真实发送
                if ("SENT".equals(wf.getCurrentState())) {
                    sendEmailWorker.sendReply(wf.getEmailId());
                }
            }
        }

        return ResponseEntity.ok(Map.of(
                "taskId", task.getTaskId(),
                "status", task.getStatus(),
                "workflowState", wf != null ? wf.getCurrentState() : "unknown",
                "decidedAt", task.getDecidedAt() != null ? task.getDecidedAt().toString() : null
        ));
    }

    /** 审批拒绝 */
    @PostMapping("/{taskId}/reject")
    public ResponseEntity<Map<String, Object>> reject(@PathVariable String taskId) {
        ApprovalTask task = approvalService.reject(taskId);

        WorkflowInstance wf = workflow.loadInstance(task.getWorkflowInstanceId()).orElse(null);
        if (wf != null) {
            Email email = emailRepo.findById(wf.getEmailId()).orElse(null);
            if (email != null) {
                workflow.resumeAfterApproval(wf, email, WorkflowEvent.APPROVAL_REJECTED, null);
            }
        }

        return ResponseEntity.ok(Map.of(
                "taskId", task.getTaskId(),
                "status", task.getStatus(),
                "workflowState", wf != null ? wf.getCurrentState() : "unknown"
        ));
    }

    /** 要求修改 → DRAFTED（带回修改意见）→ 自动重新生成草稿 */
    @PostMapping("/{taskId}/request-changes")
    public ResponseEntity<Map<String, Object>> requestChanges(
            @PathVariable String taskId, @RequestBody Map<String, String> body) {
        String feedback = body.getOrDefault("feedback", "Changes requested");
        ApprovalTask task = approvalService.requestChanges(taskId, feedback);

        WorkflowInstance wf = workflow.loadInstance(task.getWorkflowInstanceId()).orElse(null);
        if (wf != null) {
            Email email = emailRepo.findById(wf.getEmailId()).orElse(null);
            if (email != null) {
                wf = workflow.resumeAfterApproval(wf, email,
                        WorkflowEvent.APPROVAL_CHANGES_REQUESTED, feedback);
                // DRAFTED 后自动推进：重新生成草稿 → 评审 → 等审批
                wf = autoAdvanceAfterRework(wf, email);
            }
        }

        return ResponseEntity.ok(Map.of(
                "taskId", task.getTaskId(),
                "status", task.getStatus(),
                "workflowState", wf != null ? wf.getCurrentState() : "unknown",
                "feedback", feedback
        ));
    }

    /** 修改后自动推进到 WAITING_APPROVAL */
    private WorkflowInstance autoAdvanceAfterRework(WorkflowInstance wf, Email email) {
        for (int step = 0; step < 10; step++) {
            String state = wf.getCurrentState();
            if ("WAITING_APPROVAL".equals(state) || "APPROVED".equals(state)
                    || "SENT".equals(state) || "NEEDS_HUMAN_REVIEW".equals(state)
                    || "REJECTED".equals(state)) {
                return wf;
            }
            try { wf = workflow.advance(wf, email); }
            catch (Exception e) { log.error("Advance failed: {}", e.getMessage()); break; }
        }
        return wf;
    }
}
