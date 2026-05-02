package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** IdempotencyKey 持久化接口。 */
public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, Long> {

    Optional<IdempotencyKey> findByKeyAndScope(String key, String scope);
}
