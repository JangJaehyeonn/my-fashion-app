package com.fashionapp.domain.avatar;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

public interface AvatarRepository extends JpaRepository<Avatar, UUID> {

    Optional<Avatar> findByIdAndUserId(UUID id, UUID userId);

    Optional<Avatar> findFirstByUserIdAndSelectedTrueOrderByCreatedAtDesc(UUID userId);

    /** Un-selects the user's current avatar (the row stays). */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Avatar a set a.selected = false where a.userId = :userId and a.selected = true")
    int unselectAll(@Param("userId") UUID userId);

    /** DELETE /api/avatar: un-select and forget height and weight on every row of the user. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update Avatar a set a.selected = false, a.heightCm = null, a.weightKg = null where a.userId = :userId")
    int clearAll(@Param("userId") UUID userId);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from Avatar a where a.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
