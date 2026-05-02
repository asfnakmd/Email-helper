package com.yourorg.mailagent.memory;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** 长期偏好存储接口，§9。MySQL 结构化偏好数据。 */
public interface MemoryPreferenceRepository extends JpaRepository<MemoryPreference, Long> {

    Optional<MemoryPreference> findByTenantIdAndUserId(String tenantId, String userId);
}
