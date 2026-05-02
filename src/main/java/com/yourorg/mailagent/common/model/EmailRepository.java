package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** Email 聚合根持久化接口。 */
public interface EmailRepository extends JpaRepository<Email, Long> {

    Optional<Email> findByTenantIdAndMessageId(String tenantId, String messageId);
}
