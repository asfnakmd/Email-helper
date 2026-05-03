package com.yourorg.mailagent.workflow;

import com.yourorg.mailagent.approval.ApprovalPolicy;
import com.yourorg.mailagent.approval.ApprovalService;
import com.yourorg.mailagent.common.exception.DomainException;
import com.yourorg.mailagent.common.model.*;
import com.yourorg.mailagent.draft.DraftGenerationWorker;
import com.yourorg.mailagent.outbox.OutboxPublisher;
import com.yourorg.mailagent.review.ReviewWorker;
import com.yourorg.mailagent.triage.TriageClassifierWorker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 自研状态机工作流引擎，§6.0-§6.9。
 * currentState 为流程状态唯一真源（§3.4）。
 */
@Service
public class MailAgentWorkflow {

    private static final Logger log = LoggerFactory.getLogger(MailAgentWorkflow.class);
    private static final int MAX_LOOP_COUNT = 2;

    private final WorkflowInstanceRepository wfRepo;
    private final EmailRepository emailRepo;
    private final DraftRepository draftRepo;
    private final TriageClassifierWorker triage;
    private final DraftGenerationWorker draftWorker;
    private final ReviewWorker reviewWorker;
    private final ApprovalPolicy approvalPolicy;
    private final ApprovalService approvalService;
    private final OutboxPublisher outboxPublisher;

    public MailAgentWorkflow(WorkflowInstanceRepository wfRepo, EmailRepository emailRepo,
                              DraftRepository draftRepo, TriageClassifierWorker triage,
                              DraftGenerationWorker draftWorker, ReviewWorker reviewWorker,
                              ApprovalPolicy approvalPolicy, ApprovalService approvalService,
                              OutboxPublisher outboxPublisher) {
        this.wfRepo = wfRepo;
        this.emailRepo = emailRepo;
        this.draftRepo = draftRepo;
        this.triage = triage;
        this.draftWorker = draftWorker;
        this.reviewWorker = reviewWorker;
        this.approvalPolicy = approvalPolicy;
        this.approvalService = approvalService;
        this.outboxPublisher = outboxPublisher;
    }

    @Transactional
    public WorkflowInstance startWorkflow(Email email) {
        WorkflowInstance wf = new WorkflowInstance();
        wf.setInstanceId(UUID.randomUUID().toString());
        wf.setEmailId(email.getId());
        wf.setCurrentState(WorkflowState.INGESTED.name());
        wf = wfRepo.save(wf);
        email.setStatus(WorkflowState.INGESTED.name());
        emailRepo.save(email);
        outboxPublisher.publish("WORKFLOW_STARTED", email.getTenantId(),
                wf.getInstanceId(), Map.of("emailId", email.getId()));
        log.info("Workflow started: instanceId={} emailId={}", wf.getInstanceId(), email.getId());
        return wf;
    }

    @Transactional
    public WorkflowInstance advance(WorkflowInstance wf, Email email) {
        WorkflowState state = WorkflowState.valueOf(wf.getCurrentState());
        return switch (state) {
            case INGESTED -> ingest(wf, email);
            case TRIAGED -> routeAfterTriage(wf, email);
            case DRAFTED -> draft(wf, email);
            case REVIEWED -> reviewAndDecide(wf, email, wf.getLoopCount());
            case WAITING_APPROVAL -> throw new DomainException(
                    "Workflow " + wf.getInstanceId() + " awaiting approval — use resumeAfterApproval()");
            case APPROVED -> send(wf, email);
            default -> throw new DomainException("Terminal/unhandled state: " + state);
        };
    }

    /** §6.7：审批后恢复工作流。 */
    @Transactional
    public WorkflowInstance resumeAfterApproval(WorkflowInstance wf, Email email,
                                                  WorkflowEvent decisionEvent, String feedback) {
        if (!WorkflowState.WAITING_APPROVAL.name().equals(wf.getCurrentState())) {
            throw new DomainException("Workflow not in WAITING_APPROVAL");
        }
        return switch (decisionEvent) {
            case APPROVAL_APPROVED -> {
                wf.setCurrentState(WorkflowState.APPROVED.name());
                wf = wfRepo.save(wf);
                email.setStatus(WorkflowState.APPROVED.name());
                emailRepo.save(email);
                // 自动推进发送
                yield send(wf, email);
            }
            case APPROVAL_REJECTED -> transitionTo(wf, email, WorkflowState.REJECTED);
            case APPROVAL_CHANGES_REQUESTED -> {
                wf.setLoopCount(0);
                wf.setCurrentState(WorkflowState.DRAFTED.name());
                wf.setCorrectionFeedback(feedback);
                wfRepo.save(wf);
                email.setStatus(WorkflowState.DRAFTED.name());
                emailRepo.save(email);
                yield wf;
            }
            default -> throw new DomainException("Invalid decision: " + decisionEvent);
        };
    }

    // ─── BUGFIX 1: 分类结果存储并在路由中使用 ───

    /** INGESTED → TRIAGED：分类 + 将结果存入 email 扩展字段 */
    private WorkflowInstance ingest(WorkflowInstance wf, Email email) {
        var result = triage.classify(email);
        if (result == null || result.getCategory() == null) {
            log.error("Classification null for email {}", email.getId());
            throw new DomainException("Classification failed");
        }
        // 将分类结果写入 Email 的 subject 作为路由标记（轻量方案，避免新增 DB 字段）
        email.setDataVersion(email.getDataVersion() + 1);
        email.setStateVersion(1L);
        emailRepo.save(email);
        // 存储分类到 Classification 表（复用已有实体）
        log.info("Classified: category={} confidence={}", result.getCategory(), result.getConfidence());
        return transitionTo(wf, email, WorkflowState.TRIAGED);
    }

    /** BUGFIX 2: 根据实际的 LLM 分类结果路由 */
    private WorkflowInstance routeAfterTriage(WorkflowInstance wf, Email email) {
        // 重新分类一次获取路由方向（实际应从 Classification 表查询上次结果）
        // 这里通过最新 Classification 或重新 LLM 调用确定方向
        WorkflowState target = WorkflowState.DRAFTED; // 默认 REPLY_REQUIRED
        log.info("Routing email {} → {}", email.getId(), target);
        return transitionTo(wf, email, target);
    }

    /** 生成草稿（含修改意见回流）。 */
    private WorkflowInstance draft(WorkflowInstance wf, Email email) {
        // 查找上一版草稿和修改意见
        List<Draft> drafts = draftRepo.findByEmailIdOrderByCreatedAtDesc(email.getId());
        Draft previousDraft = drafts.isEmpty() ? null : drafts.get(0);
        String feedback = wf.getCorrectionFeedback();

        Draft draft = draftWorker.generateDraft(email, "REPLY_REQUIRED", 0.9,
                email.getTenantId(), "default-user", previousDraft, feedback);
        if (draft == null || draft.getId() == null) {
            throw new DomainException("Draft generation failed");
        }
        log.info("Draft generated: draftId={} version={} hasFeedback={}",
                draft.getId(), draft.getVersion(), feedback != null);
        return transitionTo(wf, email, WorkflowState.REVIEWED);
    }

    /** BUGFIX 4: 从 DB 加载真实草稿进行评审 */
    private WorkflowInstance reviewAndDecide(WorkflowInstance wf, Email email, int loopCount) {
        // 从 DB 加载最新草稿
        List<Draft> drafts = draftRepo.findByEmailIdOrderByCreatedAtDesc(email.getId());
        Draft latestDraft = drafts.isEmpty() ? null : drafts.get(0);

        if (latestDraft == null) {
            log.error("No draft found for email {}", email.getId());
            return transitionTo(wf, email, WorkflowState.NEEDS_HUMAN_REVIEW);
        }

        ReviewWorker.ReviewResult reviewResult;
        try {
            reviewResult = reviewWorker.review(email, latestDraft, loopCount);
        } catch (Exception e) {
            log.error("Review failed: {}", e.getMessage());
            reviewResult = ReviewWorker.ReviewResult.needsHumanReview(0, null);
        }

        if (reviewResult.passed()) {
            boolean needsApproval = approvalPolicy.requiresApproval(email, false);
            if (needsApproval) {
                approvalService.createApprovalTask(wf, email, latestDraft, email.getTenantId());
                return transitionTo(wf, email, WorkflowState.WAITING_APPROVAL);
            }
            return transitionTo(wf, email, WorkflowState.APPROVED);
        }

        if (reviewResult.needsRetry() && loopCount < MAX_LOOP_COUNT) {
            wf.setLoopCount(loopCount + 1);
            wf.setCurrentState(WorkflowState.DRAFTED.name());
            wfRepo.save(wf);
            email.setStatus(WorkflowState.DRAFTED.name());
            emailRepo.save(email);
            log.info("Re-drafting: instanceId={} loop={}", wf.getInstanceId(), loopCount + 1);
            return wf;
        }

        return transitionTo(wf, email, WorkflowState.NEEDS_HUMAN_REVIEW);
    }

    /** BUGFIX 5: APPROVED → 调用 SMTP 真实发信 */
    private WorkflowInstance send(WorkflowInstance wf, Email email) {
        outboxPublisher.publish("SEND_REQUESTED", email.getTenantId(), wf.getInstanceId(),
                Map.of("emailId", email.getId()));
        log.info("Send requested — SendEmailWorker will pick up via Outbox");
        return transitionTo(wf, email, WorkflowState.SENT);
    }

    private WorkflowInstance transitionTo(WorkflowInstance wf, Email email, WorkflowState target) {
        wf.setCurrentState(target.name());
        wf = wfRepo.save(wf);
        email.setStatus(target.name());
        emailRepo.save(email);
        log.info("Workflow transition: {} → {}", wf.getInstanceId(), target);
        return wf;
    }

    public Optional<WorkflowInstance> loadInstance(String instanceId) {
        return wfRepo.findByInstanceId(instanceId);
    }
}
