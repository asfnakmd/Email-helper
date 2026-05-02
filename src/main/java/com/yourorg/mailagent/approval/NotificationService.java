package com.yourorg.mailagent.approval;

import com.yourorg.mailagent.common.model.ApprovalTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

/**
 * 审批通知服务，§7.7。
 * - 待办中心持久化到 MySQL（由 ApprovalService 负责）
 * - WebSocket 作为实时通道（非唯一投递保证）
 * - 前端可通过 GET /api/v1/approvals/pending 兜底拉取
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final SimpMessagingTemplate messagingTemplate;

    public NotificationService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    /** 通过 WebSocket 推送审批通知。 */
    public void notifyApprovalTaskCreated(ApprovalTask task) {
        NotificationPayload payload = new NotificationPayload(
                task.getTaskId(), task.getWorkflowInstanceId(),
                task.getStatus(), task.getReason(), task.getCreatedAt().toString());

        messagingTemplate.convertAndSend("/topic/approvals", payload);
        log.info("WebSocket notification sent: taskId={}", task.getTaskId());
    }

    /** 通过 WebSocket 推送审批决策通知。 */
    public void notifyApprovalDecided(ApprovalTask task) {
        NotificationPayload payload = new NotificationPayload(
                task.getTaskId(), task.getWorkflowInstanceId(),
                task.getStatus(), task.getReason(),
                task.getDecidedAt() != null ? task.getDecidedAt().toString() : "");

        messagingTemplate.convertAndSend("/topic/approvals", payload);
        log.info("WebSocket decision notification sent: taskId={} status={}",
                task.getTaskId(), task.getStatus());
    }

    /** 通知负载。 */
    public record NotificationPayload(String taskId, String workflowInstanceId,
                                       String status, String reason, String timestamp) {}
}
