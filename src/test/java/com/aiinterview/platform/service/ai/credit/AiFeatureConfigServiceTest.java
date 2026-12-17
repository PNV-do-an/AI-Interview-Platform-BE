package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.model.entity.AiFeatureConfig;
import com.aiinterview.platform.model.repository.AiFeatureConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cache cấu hình feature: đọc DB một lần trong 60 giây, làm mới khi
 * {@code clearCache()} và fail-closed (503) khi chưa seed cấu hình.
 */
class AiFeatureConfigServiceTest {

    private static final String FEATURE = "SCAN_CV_UPLOAD";

    private AiFeatureConfigRepository repository;
    private AiFeatureConfigService service;
    private AIConfig aiConfig;

    @BeforeEach
    void setUp() {
        repository = mock(AiFeatureConfigRepository.class);
        aiConfig = new AIConfig();
        service = new AiFeatureConfigService(repository, aiConfig);
    }

    @Test
    void secondReadWithinTtlHitsCacheInsteadOfDatabase() {
        // Arrange
        when(repository.findById(FEATURE)).thenReturn(Optional.of(config("ENFORCE", true)));

        // Act
        AiFeatureConfig first = service.getRequired(FEATURE);
        AiFeatureConfig second = service.getRequired(FEATURE);

        // Assert: cùng một instance cấu hình, DB chỉ bị gọi 1 lần
        assertThat(second).isSameAs(first);
        verify(repository, times(1)).findById(FEATURE);
    }

    @Test
    void clearCacheForcesReloadFromDatabase() {
        // Arrange
        when(repository.findById(FEATURE)).thenReturn(Optional.of(config("ENFORCE", true)));
        service.getRequired(FEATURE);

        // Act
        service.clearCache();
        service.getRequired(FEATURE);

        // Assert
        verify(repository, times(2)).findById(FEATURE);
    }

    @Test
    void missingConfigThrowsFeatureDisabledWithNotConfiguredReason() {
        // Arrange
        when(repository.findById(FEATURE)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.getRequired(FEATURE))
                .isInstanceOfSatisfying(AiFeatureDisabledException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo(AiFeatureDisabledException.CODE_DISABLED);
                    assertThat(ex.getFeatureCode()).isEqualTo(FEATURE);
                    assertThat(ex.getReason()).isEqualTo("NOT_CONFIGURED");
                });
    }

    @Test
    void billingModeIsUppercasedAndUnknownFallsBackToShadow() {
        // Arrange: DB lưu chữ thường
        when(repository.findById(FEATURE)).thenReturn(Optional.of(config("enforce", true)));
        assertThat(service.getBillingMode(FEATURE)).isEqualTo(AiFeatureConfigService.MODE_ENFORCE);

        // Act: cấu hình sai/để trống không được phép trừ tiền
        service.clearCache();
        when(repository.findById(FEATURE)).thenReturn(Optional.of(config(null, true)));

        // Assert
        assertThat(service.getBillingMode(FEATURE)).isEqualTo(AiFeatureConfigService.MODE_SHADOW);
    }

    @Test
    void isChargeableReadsFlagFromConfig() {
        // Arrange
        when(repository.findById(FEATURE)).thenReturn(Optional.of(config("SHADOW", false)));

        // Act + Assert
        assertThat(service.isChargeable(FEATURE)).isFalse();
    }

    @Test
    void untouchedCvSeedUsesDeploymentGeminiWithoutChangingDatabaseEntity() {
        aiConfig.setProvider("gemini");
        aiConfig.setModel("gemini-flash-lite-latest");
        AiFeatureConfig seeded = config("SHADOW", true);
        seeded.setPriceKey("FIXED:" + FEATURE);
        when(repository.findById(FEATURE)).thenReturn(Optional.of(seeded));

        AiFeatureConfig resolved = service.getRequired(FEATURE);

        assertThat(resolved.getProvider()).isEqualTo("gemini");
        assertThat(resolved.getModel()).isEqualTo("gemini-flash-lite-latest");
        assertThat(resolved.getBillingType()).isEqualTo("FIXED");
        assertThat(resolved.getBillingMode()).isEqualTo("SHADOW");
        assertThat(seeded.getProvider()).isEqualTo("openai");
        assertThat(seeded.getBillingType()).isEqualTo("METERED");
    }

    @Test
    void customizedCvFeatureIsNotOverridden() {
        aiConfig.setProvider("gemini");
        AiFeatureConfig customized = config("SHADOW", true);
        customized.setModel("gpt-4o");
        customized.setPriceKey("FIXED:" + FEATURE);
        when(repository.findById(FEATURE)).thenReturn(Optional.of(customized));

        assertThat(service.getRequired(FEATURE)).isSameAs(customized);
    }

    @Test
    void openAiDeploymentKeepsOriginalCvSeed() {
        AiFeatureConfig seeded = config("SHADOW", true);
        seeded.setPriceKey("FIXED:" + FEATURE);
        when(repository.findById(FEATURE)).thenReturn(Optional.of(seeded));

        assertThat(service.getRequired(FEATURE)).isSameAs(seeded);
    }

    @Test
    void textScanSeedUsesGeminiButNonSeedFeatureIsNotRewritten() {
        aiConfig.setProvider("gemini");
        aiConfig.setModel("gemini-flash-lite-latest");
        AiFeatureConfig text = config("SHADOW", true);
        text.setFeatureCode("SCAN_CV_TEXT");
        text.setPriceKey("FIXED:SCAN_CV_TEXT");
        AiFeatureConfig other = config("SHADOW", true);
        other.setFeatureCode("CUSTOM_AI_FEATURE");
        other.setPriceKey("FIXED:CUSTOM_AI_FEATURE");
        when(repository.findById("SCAN_CV_TEXT")).thenReturn(Optional.of(text));
        when(repository.findById("CUSTOM_AI_FEATURE")).thenReturn(Optional.of(other));

        assertThat(service.getRequired("SCAN_CV_TEXT").getProvider()).isEqualTo("gemini");
        assertThat(service.getRequired("CUSTOM_AI_FEATURE")).isSameAs(other);
    }

    @Test
    void allOriginalAiFeatureSeedsUseOneGeminiModel() {
        aiConfig.setProvider("gemini");
        aiConfig.setModel("gemini-flash-lite-latest");
        for (String feature : java.util.List.of("SCAN_CV_UPLOAD", "SCAN_CV_TEXT",
                "EXTRACT_JD_SKILLS", "STUDY_GENERATE_QUESTIONS", "STUDY_EVAL_ANSWER",
                "AI_INTERVIEW_QUESTION", "AI_INTERVIEW_EVALUATE", "AI_INTERVIEW_TRANSCRIBE")) {
            AiFeatureConfig seeded = config("SHADOW", true);
            seeded.setFeatureCode(feature);
            seeded.setPriceKey("FIXED:" + feature);
            if ("AI_INTERVIEW_TRANSCRIBE".equals(feature)) {
                seeded.setModel("whisper-1");
                seeded.setBillingType("FIXED");
            }
            when(repository.findById(feature)).thenReturn(Optional.of(seeded));

            AiFeatureConfig resolved = service.getRequired(feature);
            assertThat(resolved.getProvider()).isEqualTo("gemini");
            assertThat(resolved.getModel()).isEqualTo("gemini-flash-lite-latest");
            assertThat(resolved.getBillingType()).isEqualTo("FIXED");
        }
    }

    @Test
    void configuredGeminiFeatureUsesDeploymentModelWithoutChangingMeteredBilling() {
        aiConfig.setProvider("gemini");
        aiConfig.setModel("gemini-flash-lite-latest");
        AiFeatureConfig configured = config("SHADOW", true);
        configured.setProvider("gemini");
        configured.setModel("gemini-other-model");
        when(repository.findById(FEATURE)).thenReturn(Optional.of(configured));

        AiFeatureConfig resolved = service.getRequired(FEATURE);
        assertThat(resolved.getModel()).isEqualTo("gemini-flash-lite-latest");
        assertThat(resolved.getBillingType()).isEqualTo("METERED");
    }

    private static AiFeatureConfig config(String billingMode, boolean chargeable) {
        return AiFeatureConfig.builder()
                .featureCode(FEATURE)
                .provider("openai")
                .model("gpt-4o-mini")
                .systemPrompt("SYSTEM-RULES")
                .maxOutputTokens(2048)
                .maxInputTokens(32000)
                .maxAttempts(2)
                .temperature(0.3)
                .chargeable(chargeable)
                .billingMode(billingMode)
                .enabled(true)
                .build();
    }
}
