package com.yourorg.mailagent.inbox;

import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.EmailRepository;
import com.yourorg.mailagent.common.model.WorkflowInstance;
import com.yourorg.mailagent.workflow.MailAgentWorkflow;
import com.yourorg.mailagent.workflow.WorkflowState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 邮件同步服务。定时轮询 IMAP → 拉取未读邮件 → 启动工作流 → 自动推进到等待审批或终态。
 */
@Service
public class EmailSyncService {

    private static final Logger log = LoggerFactory.getLogger(EmailSyncService.class);

    private static final Set<String> TERMINAL_STATES = Set.of(
            WorkflowState.ARCHIVED.name(), WorkflowState.SUMMARIZED.name(),
            WorkflowState.SENT.name(), WorkflowState.REJECTED.name(),
            WorkflowState.NEEDS_HUMAN_REVIEW.name()
    );

    private static final int MAX_ADVANCE_STEPS = 10; // 防止无限循环

    private final MailFetchService fetchService;
    private final MailAgentWorkflow workflow;
    private final EmailRepository emailRepository;

    public EmailSyncService(MailFetchService fetchService, MailAgentWorkflow workflow,
                             EmailRepository emailRepository) {
        this.fetchService = fetchService;
        this.workflow = workflow;
        this.emailRepository = emailRepository;
    }

    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT10S")
    public void pollInbox() {
        try {
            List<Email> unread = fetchService.fetchUnreadEmails(10);
            if (unread.isEmpty()) return;
            log.info("Polling inbox: fetched {} unread emails", unread.size());

            for (Email email : unread) {
                try {
                    boolean exists = emailRepository
                            .findByTenantIdAndMessageId(email.getTenantId(), email.getMessageId())
                            .isPresent();
                    if (exists) continue;

                    Email saved = emailRepository.save(email);
                    WorkflowInstance wf = workflow.startWorkflow(saved);
                    log.info("New email ingested: messageId={} subject={}", saved.getMessageId(), saved.getSubject());

                    // 自动推进工作流直到终态或 WAITING_APPROVAL
                    wf = autoAdvance(saved, wf);

                } catch (Exception e) {
                    log.error("Failed to process email: {}", e.getMessage());
                }
            }
        } catch (Exception e) {
            log.error("Inbox polling failed: {}", e.getMessage());
        }
    }

    /** 循环推进工作流直到等待审批或终态。 */
    private WorkflowInstance autoAdvance(Email email, WorkflowInstance wf) {
        for (int step = 0; step < MAX_ADVANCE_STEPS; step++) {
            if (TERMINAL_STATES.contains(wf.getCurrentState())
                    || WorkflowState.WAITING_APPROVAL.name().equals(wf.getCurrentState())) {
                log.info("Workflow {} reached stop state: {}", wf.getInstanceId(), wf.getCurrentState());
                return wf;
            }
            try {
                wf = workflow.advance(wf, email);
            } catch (Exception e) {
                log.error("Workflow advance failed at step {} state={}: {}", step, wf.getCurrentState(), e.getMessage());
                break;
            }
        }
        return wf;
    }
}
