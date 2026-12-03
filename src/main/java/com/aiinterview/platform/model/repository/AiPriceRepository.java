package com.aiinterview.platform.model.repository;

import com.aiinterview.platform.model.entity.AiPrice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AiPriceRepository extends JpaRepository<AiPrice, Long> {

    /**
     * Dòng giá mới nhất đã có hiệu lực tại {@code at} cho một unit cụ thể.
     */
    Optional<AiPrice> findFirstByProviderAndModelAndUnitAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
            String provider, String model, String unit, Instant at);

    List<AiPrice> findByProviderAndModelAndUnitOrderByEffectiveFromDesc(
            String provider, String model, String unit);
}
