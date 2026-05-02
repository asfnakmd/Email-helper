package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** ApprovalTask 持久化接口。 */
public interface ApprovalTaskRepository extends JpaRepository<ApprovalTask, Long> {

    Optional<ApprovalTask> findByTaskId(String taskId);

    java.util.List<ApprovalTask> findByStatusOrderByCreatedAtAsc(String status);
}
