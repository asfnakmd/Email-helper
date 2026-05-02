package com.yourorg.mailagent.triage;

/** 邮件分类类别。§6.2 路由规则：SPAM -> ARCHIVED, NOTIFICATION -> SUMMARIZED, REPLY_REQUIRED -> DRAFTED。 */
public enum Category {
    SPAM,
    NOTIFICATION,
    REPLY_REQUIRED
}
