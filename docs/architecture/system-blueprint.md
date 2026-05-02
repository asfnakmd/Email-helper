# Java Mail Agent 系统架构蓝图

> 基于 `java-mail-agent-rules.md`（已确认技术选型）整合输出

## 1. 架构目标与范围

构建基于 Java 的智能邮件 Agent，覆盖：
- 邮件自动分类：`spam` / `notification` / `reply_required`
- 三阶段工作流：`Triage -> Draft -> Review`
- 条件路由、自纠错回流
- Human-in-the-Loop 审批与挂起恢复
- 长期记忆（结构化偏好 + 语义记忆）
- LLM-as-Judge 质量门禁

## 2. 技术基线（已确认）

- JDK 17, Spring Boot 3.x
- 自研状态机引擎（模拟 LangGraph：节点执行 + 条件路由 + 回流重试 + 人工审批中断恢复）
- Spring AI + OpenAI（经 Spring AI 适配）
- MySQL 8（业务真源）+ Elasticsearch 8（检索/向量召回）+ Redis
- IMAP/SMTP（Jakarta Mail + Spring Boot Mail Starter）
- 邮件同步：默认 IMAP IDLE 实时监听，失败回退 IMAP SEARCH SINCE 批拉
- Flyway, OpenTelemetry + Micrometer + Prometheus + Grafana + Loki
- JUnit5 + Testcontainers + WireMock

## 3. 总体模块架构

```mermaid
graph TD
    A[api] --> B[workflow]
    A --> C[approval]
    A --> D[inbox]

    D --> B

    B --> E[triage]
    B --> F[draft]
    B --> G[review]
    B --> C
    B --> H[judge]
    B --> I[memory]
    B --> J[send]

    E --> K[AI Gateway]
    F --> K
    G --> K
    H --> K

    I --> L[(MySQL)]
    I --> M[(Elasticsearch)]

    D --> N[IMAP/SMTP]
    J --> N

    O[outbox/cdc] --> M
    L --> O

    P[observability] --> B
    P --> K
    P --> C
```

### 模块职责
- **api**：REST 入口，承接查询、审批回调、人工操作。
- **inbox**：接收 IMAP IDLE 推送 / 执行增量拉取并落库。
- **workflow**：唯一流程编排中枢，管理状态迁移与挂起恢复。
- **triage/draft/review/judge**：核心智能节点。
- **approval**：审批任务生成、通知、回调与审计。
- **memory**：偏好存取与语义召回。
- **outbox/cdc**：MySQL 到 ES 的异步一致性链路。
- **observability**：全链路 trace/metric/log 与 LLM 调用审计。

## 4. 核心领域模型与依赖

```mermaid
classDiagram
direction LR

class Email {
  +Long id
  +String tenantId
  +String messageId
  +String threadId
  +String from
  +String subject
  +Text body
  +EmailStatus status
  +Long dataVersion
  +Instant indexedAt
}

class Classification {
  +Long id
  +Long emailId
  +Category category
  +Double confidence
  +String model
  +Instant createdAt
}

class Draft {
  +Long id
  +Long emailId
  +String content
  +String tone
  +String model
  +Int version
  +DraftStatus status
  +Instant createdAt
}

class Review {
  +Long id
  +Long draftId
  +Double score
  +String verdict
  +String feedback
  +Int loopCount
  +Instant reviewedAt
}

class ApprovalTask {
  +String taskId
  +Long emailId
  +Long draftId
  +ApprovalStatus status
  +String reason
  +String assignee
  +Instant createdAt
  +Instant decidedAt
}

class MemoryPreference {
  +Long id
  +String tenantId
  +String userId
  +String tone
  +String signature
  +String forbiddenTerms
  +String approvalPolicy
  +Instant updatedAt
}

class MemoryDocument {
  +String docId
  +String tenantId
  +String userId
  +String text
  +Vector embedding
  +Map metadata
  +Instant createdAt
}

class WorkflowInstance {
  +String instanceId
  +Long emailId
  +WorkflowState currentState
  +Int retryCount
  +String idempotencyKey
  +Instant updatedAt
}

Email "1" --> "0..1" Classification : triagedAs
Email "1" --> "0..*" Draft : hasDrafts
Draft "1" --> "0..*" Review : reviewedBy
Draft "0..1" --> "0..1" ApprovalTask : requiresApproval
Email "1" --> "1" WorkflowInstance : trackedBy
MemoryPreference "1" --> "0..*" Draft : guidesStyle
MemoryDocument "0..*" --> "0..*" Draft : supportsRetrieval
Review "1" --> "0..1" Draft : requestRedraft
```

### 依赖原则
1. `api -> workflow/approval/inbox`，不越层调具体节点实现。
2. `workflow` 统一驱动 `triage/draft/review/approval/judge/memory`。
3. `triage/draft/review/judge` 统一走 AI Gateway（含降级链）。
4. `memory` 分层存储：MySQL（结构化偏好）+ ES（语义记忆）。
5. MySQL 为真源，ES 通过 outbox/cdc 异步同步。

## 5. 工作流状态机蓝图

```mermaid
stateDiagram-v2
    [*] --> INGESTED : inbox sync (push/pull)

    INGESTED --> TRIAGED : classifyEmail()

    TRIAGED --> ARCHIVED : category=SPAM（终止）
    TRIAGED --> SUMMARIZED : category=NOTIFICATION（终止）
    TRIAGED --> DRAFTED : category=REPLY_REQUIRED

    DRAFTED --> REVIEWED : draft() + judge()

    REVIEWED --> DRAFTED : score<threshold && loopCount<2（自纠错回流）
    REVIEWED --> NEEDS_HUMAN_REVIEW : score<threshold && loopCount>=2（终止）
    REVIEWED --> WAITING_APPROVAL : score>=threshold && requiresApproval=true
    REVIEWED --> APPROVED : score>=threshold && requiresApproval=false

    WAITING_APPROVAL --> APPROVED : approve(taskId)
    WAITING_APPROVAL --> REJECTED : reject(taskId)（终止）
    WAITING_APPROVAL --> DRAFTED : request_changes(taskId)

    APPROVED --> SENT : sendSuccess（终止）
    APPROVED --> SEND_FAILED : sendFailure

    SEND_FAILED --> APPROVED : retryable && retryCount<maxRetry
    SEND_FAILED --> NEEDS_HUMAN_REVIEW : retryCount>=maxRetry（终止）

    ARCHIVED --> [*]
    SUMMARIZED --> [*]
    SENT --> [*]
    REJECTED --> [*]
    NEEDS_HUMAN_REVIEW --> [*]
```

## 6. API 与组件接口草案

### 6.1 REST API（核心）
```http
POST /api/v1/inbox/events
POST /api/v1/inbox/sync
GET  /api/v1/emails/{emailId}
GET  /api/v1/workflows/{instanceId}

POST /api/v1/approvals/{taskId}/approve
POST /api/v1/approvals/{taskId}/reject
POST /api/v1/approvals/{taskId}/request-changes

POST /api/v1/drafts/{draftId}/revise
POST /api/v1/drafts/{draftId}/adopt
```

### 6.2 Service 接口（核心签名）
```java
public interface WorkflowEngine {
    WorkflowResult start(StartWorkflowCommand command);
    WorkflowResult dispatch(WorkflowEvent event);
    WorkflowResult resume(String instanceId, String taskId, ResumePayload payload);
}

public interface EmailClassifier {
    ClassificationResult classify(Email email, ClassificationContext context);
}

public interface ReplyDrafter {
    DraftResult draft(DraftCommand command);
    DraftResult redraft(RedraftCommand command);
}

public interface ReviewService {
    ReviewResult review(ReviewCommand command);
}

public interface JudgeService {
    JudgeScore scoreDraft(JudgeCommand command);
}

public interface ApprovalService {
    ApprovalTask requestApproval(ApprovalRequest request);
    void notifyTaskCreated(ApprovalTask task);
    ApprovalDecisionResult decide(String taskId, ApprovalDecision decision);
}

public interface MemoryService {
    PreferenceProfile getPreference(String tenantId, String userId);
    List<MemorySnippet> retrieveSemanticMemory(MemoryQuery query);
    void updatePreferenceOnAdoptedDraft(AdoptedDraftEvent event);
}

public interface EmailSyncService {
    void handleSyncEvent(ImapSyncEvent event);
    SyncResult pullIncremental(SyncCommand command);
}

public interface EmailSender {
    SendResult send(SendCommand command);
}

public interface ModelGateway {
    LlmResponse invoke(LlmRequest request);
}
```

### 6.3 接口约束
- 所有 command/event 必带：`tenantId`、`traceId`、`idempotencyKey`。
- 审批决策幂等键：`taskId + decisionVersion`。
- 模型降级轨迹必须返回并审计。

## 7. Human-in-the-Loop 接入设计

### 状态机表示
- `REVIEWED` 后执行审批策略。
- 命中审批规则：进入 `WAITING_APPROVAL`，写入 `approval_task`。
- 该状态仅可由审批事件恢复，禁止自动推进。

### 回调恢复
- `approve(taskId)`：`WAITING_APPROVAL -> APPROVED`
- `reject(taskId)`：`WAITING_APPROVAL -> REJECTED`
- `request_changes(taskId)`：`WAITING_APPROVAL -> DRAFTED`

### 通知机制
- 审批任务生成后主动通知前端：WebSocket / 消息总线 / 待办中心（至少一种）。
- 推荐双通道：WebSocket（实时）+ 待办中心（可追溯）。

### 幂等与并发
- 仅 `PENDING` 任务可决策。
- 并发决策采用乐观锁（version）或唯一约束防重。
- 恢复时校验 `task.instanceId == workflow.instanceId`。

## 8. 记忆系统设计（LangGraph Store 思想的 Java 落地）

### 8.1 Store 抽象
```java
public interface MemoryStore {
    PreferenceProfile getPreference(String tenantId, String userId);
    void upsertPreference(String tenantId, String userId, PreferencePatch patch);
    List<MemorySnippet> semanticSearch(MemoryQuery query);
    void appendMemoryDocument(MemoryDocument doc);
    void recordAdoption(AdoptedDraftEvent event);
}
```

### 8.2 命名空间
`tenant/{tenantId}/user/{userId}/mail-agent`

### 8.3 存储分工
- **MySQL（结构化）**：`memory_preference`, `memory_adoption_log`
- **ES（语义）**：`memory_docs`（text + embedding + metadata）

### 8.4 检索链
1. MySQL 读取偏好（强约束）
2. ES 向量召回 topK
3. 规则重排（最近性/主题/域名）
4. 组装 drafter 上下文

### 8.5 更新链
- 触发：`DraftAdoptedEvent`、显式偏好更新事件
- 事务内更新 MySQL + 写 outbox
- 异步索引 ES，失败重试与死信

### 8.6 关键约束
- 幂等键：`tenantId + draftId + adoptionVersion`
- 检索必须先做 tenant/user 权限过滤
- 仅“采纳后”写长期偏好，降低噪声

## 9. 一致性与可靠性

### 9.1 一致性模型
- MySQL 为真源
- ES 最终一致
- 查询返回 `dataVersion/indexedAt`
- 索引失败重试，超阈值告警并死信

### 9.2 失败与降级
- LLM 降级链：主模型 -> 备选模型 -> 人工草稿模式
- 触发：超时、5xx、限流、健康检查失败
- 每次降级记录：`traceId`、原模型、目标模型、原因
- 发送失败：`SEND_FAILED` 重试后可转 `NEEDS_HUMAN_REVIEW`

## 10. 可观测性与质量门禁

### 可观测字段（LLM 调用必打）
`traceId, model, latencyMs, tokensIn, tokensOut, costEstimate`

### 质量门禁
- 分类：Accuracy >= 95%
- 回复：综合评分 >= 4.2/5
- 模型或 Prompt 变更必须跑离线评测，不达标禁止上线

## 11. 实施路径（推荐）

### 迭代 0（打底）
- 建模与迁移：核心表 + outbox
- 状态机抽象：State/Event/Transition/Guard/Action
- 统一上下文字段：tenantId/traceId/idempotencyKey

### 迭代 1（最小闭环）
- Inbox 批拉 + 主流程 happy path（先无审批）
- 打通：收件 -> 分类 -> 草稿 -> 评审 -> 发送

### 迭代 2（分支与回流）
- 分类分支（spam/notification/reply_required）
- review 自纠错回流与上限控制

### 迭代 3（Human-in-the-Loop）
- WAITING_APPROVAL 挂起恢复
- 审批 API 与通知链路

### 迭代 4（记忆系统）
- 偏好存储 + 语义召回 + adopt 更新
- outbox 驱动 ES 异步索引

### 迭代 5（生产化）
- 模型降级、告警、SLO、离线评测门禁
- 全链路审计与可观测收敛

## 12. 目录映射建议

与规则文档保持一致：
- `src/main/java/com/yourorg/mailagent/workflow`
- `src/main/java/com/yourorg/mailagent/triage`
- `src/main/java/com/yourorg/mailagent/draft`
- `src/main/java/com/yourorg/mailagent/review`
- `src/main/java/com/yourorg/mailagent/approval`
- `src/main/java/com/yourorg/mailagent/memory`
- `src/main/resources/state-machine`
- `src/main/resources/prompts`

---

该蓝图已对齐当前规则中的状态机、自纠错、审批协议、记忆分层、一致性约束与降级策略，可直接作为实现基线。