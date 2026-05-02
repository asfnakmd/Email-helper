package com.yourorg.mailagent.workflow;

/** 工作流主状态枚举，§6.1 定义。WorkflowInstance.currentState 是流程状态唯一真源。 */
public enum WorkflowState {
    INGESTED,
    TRIAGED,
    DRAFTED,
    REVIEWED,
    WAITING_APPROVAL,
    APPROVED,
    SENT,
    ARCHIVED,
    SUMMARIZED,
    REJECTED,
    NEEDS_HUMAN_REVIEW,
    SEND_FAILED
}
