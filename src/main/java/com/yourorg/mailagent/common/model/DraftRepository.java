package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

/** Draft 持久化接口。 */
public interface DraftRepository extends JpaRepository<Draft, Long> {

    List<Draft> findByEmailIdOrderByCreatedAtDesc(Long emailId);
}
