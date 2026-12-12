package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.Withdrawal;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.WithdrawalStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface WithdrawalRepository extends JpaRepository<Withdrawal, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Withdrawal w where w.id = :id")
    Optional<Withdrawal> findByIdForUpdate(@Param("id") Long id);
    List<Withdrawal> findByMentorOrderByCreatedAtDesc(User mentor);
    List<Withdrawal> findByStatusOrderByCreatedAtDesc(WithdrawalStatus status);
}
