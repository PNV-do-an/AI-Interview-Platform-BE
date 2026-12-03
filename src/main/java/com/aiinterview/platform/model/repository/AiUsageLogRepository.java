package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiUsageLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiUsageLogRepository extends JpaRepository<AiUsageLog, Long> {

    List<AiUsageLog> findByRequestIdOrderByIdAsc(String requestId);
}
