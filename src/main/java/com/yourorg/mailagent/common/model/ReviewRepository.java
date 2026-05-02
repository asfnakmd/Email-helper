package com.yourorg.mailagent.common.model;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

/** Review 持久化接口。 */
public interface ReviewRepository extends JpaRepository<Review, Long> {

    List<Review> findByDraftIdOrderByReviewedAtDesc(Long draftId);
}
