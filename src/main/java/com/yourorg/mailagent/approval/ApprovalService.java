package com.yourorg.mailagent.approval;

import com.yourorg.mailagent.common.exception.DomainException;
import com.yourorg.mailagent.common.model.ApprovalTask;
import com.yourorg.mailagent.common.model.ApprovalTaskRepository;
import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.WorkflowInstance;
import com.yourorg.mailagent.outbox.OutboxPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 审批服务，§6.7 + §7.7。
 * - 创建审批任务并持久化
 * - 发布审批通知事件到 Outbox
 * - 处理审批决策并触发状态机恢复
 */
@Service
public class ApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);

    private final ApprovalTaskRepository repository;
    private final ApprovalPolicy policy;
    private final OutboxPublisher outboxPublisher;

    public ApprovalService(ApprovalTaskRepository repository, ApprovalPolicy policy,
                            OutboxPublisher outboxPublisher) {
        this.repository = repository;
        this.policy = policy;
        this.outboxPublisher = outboxPublisher;
    }

    /** 创建审批任务（§6.7：状态进入 WAITING_APPROVAL 时调用）。 */
    @Transactional
    public ApprovalTask createApprovalTask(WorkflowInstance instance, Email email, Draft draft,
                                            String tenantId) {
        String reason = policy.getApprovalReason(email);

        ApprovalTask task = new ApprovalTask();
        task.setTaskId(UUID.randomUUID().toString());
        task.setWorkflowInstanceId(instance.getInstanceId());
        task.setEmailId(email.getId());
        task.setDraftId(draft.getId());
        task.setStatus("PENDING");
        task.setReason(reason);
        ApprovalTask saved = repository.save(task);

        // §7.7：发布审批通知到 Outbox（稍后由 NotificationService 消费）
        outboxPublisher.publish("APPROVAL_TASK_CREATED", tenantId,
                instance.getInstanceId(),
                Map.of("taskId", saved.getTaskId(), "reason", reason));

        log.info("Approval task created: taskId={} instanceId={} reason={}",
                saved.getTaskId(), instance.getInstanceId(), reason);
        return saved;
    }

    /** §6.7：批准。 */
    @Transactional
    public ApprovalTask approve(String taskId) {
        ApprovalTask task = getPendingTask(taskId);
        task.setStatus("APPROVED");
        task.setDecidedAt(Instant.now());
        ApprovalTask saved = repository.save(task);
        log.info("Approval task approved: taskId={}", taskId);
        publishDecision(saved, "APPROVAL_APPROVED");
        return saved;
    }

    /** §6.7：拒绝。 */
    @Transactional
    public ApprovalTask reject(String taskId) {
        ApprovalTask task = getPendingTask(taskId);
        task.setStatus("REJECTED");
        task.setDecidedAt(Instant.now());
        ApprovalTask saved = repository.save(task);
        log.info("Approval task rejected: taskId={}", taskId);
        publishDecision(saved, "APPROVAL_REJECTED");
        return saved;
    }

    /** §6.7：要求修改，附带反馈意见回流到 Draft。 */
    @Transactional
    public ApprovalTask requestChanges(String taskId, String feedback) {
        ApprovalTask task = getPendingTask(taskId);
        task.setStatus("CHANGES_REQUESTED");
        task.setReason(feedback);
        task.setDecidedAt(Instant.now());
        ApprovalTask saved = repository.save(task);

        log.info("Approval task changes requested: taskId={} feedback={}", taskId, feedback);

        outboxPublisher.publish("APPROVAL_CHANGES_REQUESTED", "default",
                task.getWorkflowInstanceId(),
                Map.of("taskId", taskId, "feedback", feedback));
        return saved;
    }

    /** 获取待处理的审批任务列表。 */
    public List<ApprovalTask> getPendingTasks() {
        return repository.findByStatusOrderByCreatedAtAsc("PENDING");
    }

    /** 根据 taskId 获取审批任务。 */
    public ApprovalTask getByTaskId(String taskId) {
        return repository.findByTaskId(taskId)
                .orElseThrow(() -> new DomainException("Approval task not found: " + taskId));
    }

    private ApprovalTask getPendingTask(String taskId) {
        ApprovalTask task = getByTaskId(taskId);
        if (!"PENDING".equals(task.getStatus())) {
            throw new DomainException("Approval task " + taskId + " is already " + task.getStatus());
        }
        return task;
    }

    private void publishDecision(ApprovalTask task, String eventType) {
        outboxPublisher.publish(eventType, "default", task.getWorkflowInstanceId(),
                Map.of("taskId", task.getTaskId(), "status", task.getStatus()));
    }
}
