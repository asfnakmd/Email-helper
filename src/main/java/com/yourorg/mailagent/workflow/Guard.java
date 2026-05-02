package com.yourorg.mailagent.workflow;

import com.yourorg.mailagent.common.model.WorkflowInstance;

import java.util.Map;

/** 状态迁移守卫条件。返回 true 时允许迁移执行。 */
@FunctionalInterface
public interface Guard {
    boolean evaluate(WorkflowInstance instance, Map<String, Object> context);
}
