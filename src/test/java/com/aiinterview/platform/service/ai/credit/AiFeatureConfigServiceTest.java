package com.aiinterview.platform.service.ai.credit;

import com.aiinterview.platform.common.exception.AiFeatureDisabledException;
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

    @BeforeEach
    void setUp() {
        repository = mock(AiFeatureConfigRepository.class);
        service = new AiFeatureConfigService(repository);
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
