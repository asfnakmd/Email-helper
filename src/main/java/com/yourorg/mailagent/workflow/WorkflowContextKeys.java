package com.yourorg.mailagent.workflow;

/** 工作流上下文 Map 中使用的键常量。 */
public final class WorkflowContextKeys {

    private WorkflowContextKeys() {}

    /** 分类结果：SPAM / NOTIFICATION / REPLY_REQUIRED */
    public static final String CATEGORY = "category";
    /** 评审分数 (Double) */
    public static final String SCORE = "score";
    /** 是否需要审批 (Boolean) */
    public static final String REQUIRES_APPROVAL = "requiresApproval";
    /** 审批 / 操作原因 (String) */
    public static final String REASON = "reason";
    /** 审批任务 taskId */
    public static final String TASK_ID = "taskId";
}
