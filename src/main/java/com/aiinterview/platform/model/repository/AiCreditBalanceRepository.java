package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiCreditBalance;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AiCreditBalanceRepository extends JpaRepository<AiCreditBalance, Long> {

    Optional<AiCreditBalance> findByUserId(Long userId);

    /**
     * Khoá bi quan trên dòng số dư của user, theo pattern
     * {@code WalletRepository.findByUserForUpdate}.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from AiCreditBalance b where b.user.id = :userId")
    Optional<AiCreditBalance> findByUserIdForUpdate(@Param("userId") Long userId);
}
