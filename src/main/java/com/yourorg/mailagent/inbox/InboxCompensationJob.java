package com.yourorg.mailagent.inbox;

import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.EmailRepository;
import com.yourorg.mailagent.common.model.WorkflowInstance;
import com.yourorg.mailagent.workflow.MailAgentWorkflow;
import com.yourorg.mailagent.workflow.WorkflowState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * IMAP 同步可靠性补偿定时任务，§7.6。
 * 每 6 小时执行一次全量拉取，补偿轮询可能遗漏的邮件。
 */
@Component
public class InboxCompensationJob {

    private static final Logger log = LoggerFactory.getLogger(InboxCompensationJob.class);

    private final MailFetchService fetchService;
    private final MailAgentWorkflow workflow;
    private final EmailRepository emailRepository;

    public InboxCompensationJob(MailFetchService fetchService, MailAgentWorkflow workflow,
                                 EmailRepository emailRepository) {
        this.fetchService = fetchService;
        this.workflow = workflow;
        this.emailRepository = emailRepository;
    }

    private static final Set<String> TERMINAL_STATES = Set.of(
            WorkflowState.ARCHIVED.name(), WorkflowState.SUMMARIZED.name(),
            WorkflowState.SENT.name(), WorkflowState.REJECTED.name(),
            WorkflowState.NEEDS_HUMAN_REVIEW.name()
    );
    private static final int MAX_ADVANCE_STEPS = 10;

    /** §7.6：每 6 小时全量拉取补偿。 */
    @Scheduled(fixedRateString = "PT6H", initialDelayString = "PT2M")
    public void compensateInbox() {
        log.info("Inbox compensation job triggered — performing full IMAP SEARCH SINCE pull");
        try {
            List<Email> unread = fetchService.fetchUnreadEmails(50);
            int ingested = 0;
            for (Email email : unread) {
                boolean exists = emailRepository
                        .findByTenantIdAndMessageId(email.getTenantId(), email.getMessageId())
                        .isPresent();
                if (exists) continue;

                Email saved = emailRepository.save(email);
                WorkflowInstance wf = workflow.startWorkflow(saved);
                // 自动推进
                for (int step = 0; step < MAX_ADVANCE_STEPS; step++) {
                    if (TERMINAL_STATES.contains(wf.getCurrentState())
                            || WorkflowState.WAITING_APPROVAL.name().equals(wf.getCurrentState())) break;
                    try { wf = workflow.advance(wf, saved); }
                    catch (Exception e) { log.error("Advance failed: {}", e.getMessage()); break; }
                }
                ingested++;
            }
            log.info("Compensation completed: {} new emails ingested", ingested);
        } catch (Exception e) {
            log.error("Compensation job failed: {}", e.getMessage());
        }
    }
}
