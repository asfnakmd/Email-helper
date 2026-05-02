package com.yourorg.mailagent.workflow;

/** 状态迁移定义：源状态 + 事件 → 目标状态，可附带守卫条件和动作。 */
public class Transition {

    private final WorkflowState source;
    private final WorkflowState target;
    private final WorkflowEvent event;
    private final Guard guard;
    private final Action action;
    private final String description;

    public Transition(WorkflowState source, WorkflowState target, WorkflowEvent event,
                      Guard guard, Action action, String description) {
        this.source = source;
        this.target = target;
        this.event = event;
        this.guard = guard;
        this.action = action;
        this.description = description;
    }

    /** 无条件迁移快捷方法。 */
    public static Transition of(WorkflowState source, WorkflowState target,
                                 WorkflowEvent event, String description) {
        return new Transition(source, target, event, null, null, description);
    }

    /** 带守卫条件的迁移。 */
    public static Transition guarded(WorkflowState source, WorkflowState target,
                                      WorkflowEvent event, Guard guard, String description) {
        return new Transition(source, target, event, guard, null, description);
    }

    /** 带守卫 + 动作的迁移。 */
    public static Transition full(WorkflowState source, WorkflowState target,
                                   WorkflowEvent event, Guard guard, Action action,
                                   String description) {
        return new Transition(source, target, event, guard, action, description);
    }

    public WorkflowState source() { return source; }
    public WorkflowState target() { return target; }
    public WorkflowEvent event() { return event; }
    public Guard guard() { return guard; }
    public Action action() { return action; }
    public String description() { return description; }
}
