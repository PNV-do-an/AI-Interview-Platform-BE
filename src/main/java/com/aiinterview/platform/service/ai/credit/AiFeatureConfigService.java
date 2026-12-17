package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.repository.AiFeatureConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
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

    private static final Set<String> GEMINI_SEEDED_FEATURES = Set.of(
            "SCAN_CV_UPLOAD", "SCAN_CV_TEXT", "EXTRACT_JD_SKILLS",
            "STUDY_GENERATE_QUESTIONS", "STUDY_EVAL_ANSWER",
            "AI_INTERVIEW_QUESTION", "AI_INTERVIEW_EVALUATE",
            "AI_INTERVIEW_TRANSCRIBE");

    private final AiFeatureConfigRepository featureConfigRepository;
    private final AIConfig aiConfig;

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
        config = resolveGeminiConfig(config);
        cache.put(featureCode, new CachedConfig(config, Instant.now()));
        return config;
    }

    /**
     * The original feature seeds hardcode OpenAI. On a Gemini deployment, the
     * deployment model is the only model used. Seeded text features use their
     * existing fixed-request prices rather than invented Gemini token rates.
     * Never mutate the JPA entity or silently change a custom metered price.
     */
    private AiFeatureConfig resolveGeminiConfig(AiFeatureConfig config) {
        String feature = config.getFeatureCode();
        if (!"gemini".equalsIgnoreCase(aiConfig.getProvider())
                || aiConfig.getModel() == null || aiConfig.getModel().isBlank()) {
            return config;
        }
        boolean originalSeed = GEMINI_SEEDED_FEATURES.contains(feature)
                && "openai".equalsIgnoreCase(config.getProvider())
                && ("AI_INTERVIEW_TRANSCRIBE".equals(feature)
                    ? "whisper-1".equals(config.getModel()) && "FIXED".equalsIgnoreCase(config.getBillingType())
                    : "gpt-4o-mini".equals(config.getModel()) && "METERED".equalsIgnoreCase(config.getBillingType()))
                && ("FIXED:" + feature).equals(config.getPriceKey());
        boolean configuredGemini = "gemini".equalsIgnoreCase(config.getProvider());
        if (!originalSeed && !configuredGemini) {
            return config; // complete() rejects non-Gemini providers in Gemini-only mode.
        }
        if (configuredGemini && aiConfig.getModel().equals(config.getModel())) {
            return config;
        }
        log.info("ai.feature_config.gemini_model featureCode={} model={}", feature, aiConfig.getModel());
        return AiFeatureConfig.builder()
                .featureCode(feature)
                .provider("gemini")
                .model(aiConfig.getModel())
                .systemPrompt(config.getSystemPrompt())
                .maxOutputTokens(config.getMaxOutputTokens())
                .maxInputTokens(config.getMaxInputTokens())
                .maxAttempts(config.getMaxAttempts())
                .temperature(config.getTemperature())
                .chargeable(config.isChargeable())
                .billingMode(config.getBillingMode())
                .billingType(originalSeed ? "FIXED" : config.getBillingType())
                .enabled(config.isEnabled())
                .priceKey(config.getPriceKey())
                .configVersion(config.getConfigVersion())
                .updatedAt(config.getUpdatedAt())
                .build();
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
