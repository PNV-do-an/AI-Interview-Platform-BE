package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiCreditPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.List;

public interface AiCreditPeriodRepository extends JpaRepository<AiCreditPeriod, Long> {

    Optional<AiCreditPeriod> findByUserIdAndPeriod(Long userId, String period);

    List<AiCreditPeriod> findByUserIdAndPeriodLessThanOrderByPeriodAsc(Long userId, String period);
}
