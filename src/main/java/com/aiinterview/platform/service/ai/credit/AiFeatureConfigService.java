package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.repository.AiFeatureConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Đọc cấu hình theo feature từ {@code ai_feature_config} kèm cache ngắn.
 *
 * <p>Cache 60 giây để admin sửa DB là có hiệu lực mà không cần restart
 * (AC-FEATURE-CFG-05) mà không phải query DB mỗi lần gọi AI. Request đang chạy
 * giữ nguyên object cấu hình đã đọc (snapshot), nên không bị đổi giữa các attempt.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiFeatureConfigService {

    /** Thời gian sống của cache cấu hình feature (giây) — AC-FEATURE-CFG-05/SHADOW-04. */
    public static final int CACHE_TTL_SECONDS = 60;

    public static final String MODE_OFF = "OFF";
    public static final String MODE_SHADOW = "SHADOW";
    public static final String MODE_ENFORCE = "ENFORCE";

    private final AiFeatureConfigRepository featureConfigRepository;

    private final ConcurrentHashMap<String, CachedConfig> cache = new ConcurrentHashMap<>();

    /**
     * Cấu hình bắt buộc phải có cho feature.
     *
     * @throws AiFeatureDisabledException nếu chưa seed dòng cấu hình
     */
    public AiFeatureConfig getRequired(String featureCode) {
        if (featureCode == null || featureCode.isBlank()) {
            throw AiFeatureDisabledException.notConfigured(String.valueOf(featureCode));
        }
        Optional<AiFeatureConfig> cached = readCache(featureCode);
        if (cached.isPresent()) {
            return cached.get();
        }
        AiFeatureConfig config = featureConfigRepository.findById(featureCode)
                .orElseThrow(() -> {
                    log.error("ai.feature_config.missing featureCode={}", featureCode);
                    return AiFeatureDisabledException.notConfigured(featureCode);
                });
        cache.put(featureCode, new CachedConfig(config, Instant.now()));
        return config;
    }

    /** Feature có tính credit cho người dùng hay không (admin/batch thường là false). */
    public boolean isChargeable(String featureCode) {
        return getRequired(featureCode).isChargeable();
    }

    /**
     * Billing mode hiện hành, đã chuẩn hoá về chữ hoa.
     *
     * <p>Giá trị lạ (null/rỗng) được coi là {@code SHADOW} để không bao giờ vô tình
     * trừ tiền khi cấu hình sai.</p>
     */
    public String getBillingMode(String featureCode) {
        return normalizeMode(getRequired(featureCode).getBillingMode());
    }

    /** Xoá cache (gọi sau khi admin sửa cấu hình, và trong test). */
    public void clearCache() {
        cache.clear();
    }

    private Optional<AiFeatureConfig> readCache(String featureCode) {
        CachedConfig entry = cache.get(featureCode);
        if (entry == null) {
            return Optional.empty();
        }
        if (Duration.between(entry.cachedAt(), Instant.now()).getSeconds() >= CACHE_TTL_SECONDS) {
            cache.remove(featureCode, entry);
            return Optional.empty();
        }
        return Optional.of(entry.config());
    }

    /** Chuẩn hoá billing mode; null/rỗng/không nhận diện ⇒ SHADOW. */
    public static String normalizeMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return MODE_SHADOW;
        }
        return switch (rawMode.trim().toUpperCase(Locale.ROOT)) {
            case MODE_OFF -> MODE_OFF;
            case MODE_ENFORCE -> MODE_ENFORCE;
            default -> MODE_SHADOW;
        };
    }

    private record CachedConfig(AiFeatureConfig config, Instant cachedAt) {
    }
}
