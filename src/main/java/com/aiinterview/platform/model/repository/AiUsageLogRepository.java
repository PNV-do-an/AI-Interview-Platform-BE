package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiUsageLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface AiUsageLogRepository extends JpaRepository<AiUsageLog, Long> {

    List<AiUsageLog> findByRequestIdOrderByIdAsc(String requestId);

    /**
     * Tổng hợp 24 giờ cho thẻ sức khoẻ AI. Mỗi attempt là một dòng nên
     * {@code totalAttempts} khác {@code requestCount} (distinct requestId).
     */
    @Query("""
            select count(l) as totalAttempts,
                   count(distinct l.requestId) as requestCount,
                   sum(case when l.outcome = 'SUCCESS' then 1 else 0 end) as successCount,
                   avg(l.durationMs) as avgLatencyMs,
                   sum(coalesce(l.inputTokens, 0)) as inputTokens,
                   sum(coalesce(l.outputTokens, 0)) as outputTokens
            from AiUsageLog l
            where l.createdAt >= :since
            """)
    UsageSummary summarizeSince(@Param("since") LocalDateTime since);

    interface UsageSummary {
        long getTotalAttempts();

        long getRequestCount();

        Long getSuccessCount();

        Double getAvgLatencyMs();

        Long getInputTokens();

        Long getOutputTokens();
    }
}
