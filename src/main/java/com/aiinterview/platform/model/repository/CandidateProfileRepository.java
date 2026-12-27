package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.CandidateProfile;
import com.aiinterview.platform.model.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CandidateProfileRepository extends JpaRepository<CandidateProfile, Long> {

    Optional<CandidateProfile> findByUser(User user);

    /** Atomic view counter: no entity load and no updatedAt change. */
    @Modifying
    @Query("update CandidateProfile p set p.profileViews = coalesce(p.profileViews, 0) + 1 where p.user.id = :userId")
    int incrementProfileViews(@Param("userId") Long userId);
}
