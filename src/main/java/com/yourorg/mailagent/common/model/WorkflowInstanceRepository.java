package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** WorkflowInstance 持久化接口。 */
public interface WorkflowInstanceRepository extends JpaRepository<WorkflowInstance, Long> {

    Optional<WorkflowInstance> findByInstanceId(String instanceId);

    Optional<WorkflowInstance> findByEmailId(Long emailId);
}
