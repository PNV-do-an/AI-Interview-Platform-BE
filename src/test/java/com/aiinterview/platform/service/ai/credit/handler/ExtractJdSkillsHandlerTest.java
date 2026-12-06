package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Feature {@code EXTRACT_JD_SKILLS}: system = luật/schema (không chứa JD), user = JD thô.
 * Feature này {@code chargeable=false} nhưng vẫn phải đi qua khung để ghi usage log
 * (AC-FEATURE-CFG-06) — phần credit không có ở handler.
 */
class ExtractJdSkillsHandlerTest {

    private static final String JD_TEXT = "CONFIDENTIAL-JD-ACME: We need Kotlin and Jetpack Compose";

    private final AiResponseValidator validator = new AiResponseValidator(new ObjectMapper());
    private final ExtractJdSkillsHandler handler = new ExtractJdSkillsHandler(validator);

    @Test
    void featureCodeMatchesSeededConfig() {
        assertThat(handler.featureCode()).isEqualTo("EXTRACT_JD_SKILLS");
    }

    @Test
    void systemPromptContainsNoJdDataAndIsStableAcrossAttempts() {
        // Act
        AiCompletionRequest first = handler.buildRequest(JD_TEXT, null);
        AiCompletionRequest retry = handler.buildRequest(JD_TEXT, "AI không trích xuất được kỹ năng nào từ JD");

        // Assert: system prompt chỉ là luật/schema, không lộ JD
        assertThat(first.getSystemPrompt()).isNotBlank();
        assertThat(first.getSystemPrompt()).isEqualTo(retry.getSystemPrompt());
        assertThat(first.getSystemPrompt())
                .doesNotContain("CONFIDENTIAL-JD-ACME")
                .contains("Extract the technical skills");
    }

    @Test
    void userPromptCarriesOnlyRawJd() {
        // Act
        AiCompletionRequest request = handler.buildRequest(JD_TEXT, null);

        // Assert
        assertThat(request.getUserPrompt()).isEqualTo(JD_TEXT);
    }

    @Test
    void parseReturnsNonBlankSkills() {
        // Arrange: provider trả thêm phần tử rỗng/khoảng trắng
        String json = "{\"skills\": [\" Kotlin \", \"\", \"Jetpack Compose\"]}";

        // Act
        List<String> skills = handler.parse(response(json));

        // Assert
        assertThat(skills).containsExactly("Kotlin", "Jetpack Compose");
    }

    @Test
    void parseRejectsEmptySkillListWithConcreteMessage() {
        // Act & Assert: thông điệp cụ thể trở thành feedback của lần thử sau (AC-METERING-06)
        assertThatThrownBy(() -> handler.parse(response("{\"skills\": []}")))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("không trích xuất được kỹ năng");
    }

    @Test
    void parseRejectsNonJsonContent() {
        assertThatThrownBy(() -> handler.parse(response("xin chào")))
                .isInstanceOf(AiInvalidOutputException.class);
    }

    private static AiResponse response(String content) {
        return AiResponse.builder()
                .content(content)
                .finishReason(AiResponseValidator.FINISH_STOP)
                .build();
    }
}
