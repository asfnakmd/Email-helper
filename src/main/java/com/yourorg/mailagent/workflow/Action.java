package com.yourorg.mailagent.workflow;

import com.yourorg.mailagent.common.model.WorkflowInstance;

import java.util.Map;

/** 状态迁移时执行的副作用动作。 */
@FunctionalInterface
public interface Action {
    void execute(WorkflowInstance instance, Map<String, Object> context);
}
