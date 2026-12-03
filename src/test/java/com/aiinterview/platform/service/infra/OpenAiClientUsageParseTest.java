package com.aiinterview.platform.service.infra;

import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parse usage/finishReason từ payload provider giả — không gọi mạng.
 *
 * <p>Mỗi test chia 3 khối comment Arrange → Act → Assert.</p>
 */
class OpenAiClientUsageParseTest {

    private OpenAiClient client;

    @BeforeEach
    void setUp() {
        AIConfig config = new AIConfig();
        config.setProvider("openai");
        config.setApiKey("test-key");
        client = new OpenAiClient(config, new ObjectMapper());
    }

    @Test
    void parseOpenAiResponseKeepsContentUsageAndFinishReason() {
        // Arrange: payload OpenAI-compatible có đủ usage
        String payload = """
                {
                  "model": "gpt-4o-mini",
                  "choices": [
                    {"message": {"content": "{\\"ok\\":true}"}, "finish_reason": "stop"}
                  ],
                  "usage": {"prompt_tokens": 3000, "completion_tokens": 1000, "total_tokens": 4000}
                }
                """;

        // Act
        AiResponse response = client.parseOpenAiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getProvider()).isEqualTo("openai");
        assertThat(response.getModel()).isEqualTo("gpt-4o-mini");
        assertThat(response.getContent()).isEqualTo("{\"ok\":true}");
        assertThat(response.getFinishReason()).isEqualTo("stop");
        assertThat(response.getUsage()).isNotNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(3000);
        assertThat(response.getUsage().getCompletionTokens()).isEqualTo(1000);
        assertThat(response.getUsage().getTotalTokens()).isEqualTo(4000);
    }

    @Test
    void parseOpenAiResponseWithoutUsageReturnsNullUsageInsteadOfThrowing() {
        // Arrange: provider không trả khối usage
        String payload = """
                {"model":"gpt-4o-mini","choices":[{"message":{"content":"hello"},"finish_reason":"stop"}]}
                """;

        // Act
        AiResponse response = client.parseOpenAiResponse(payload, "fallback-model");

        // Assert: tầng trên sẽ fail-closed, transport không ném lỗi riêng
        assertThat(response.getContent()).isEqualTo("hello");
        assertThat(response.getUsage()).isNull();
    }

    @Test
    void parseGeminiResponseMapsUsageMetadata() {
        // Arrange
        String payload = """
                {
                  "modelVersion": "gemini-1.5-flash",
                  "candidates": [
                    {"content": {"parts": [{"text": "xin chào"}]}, "finishReason": "STOP"}
                  ],
                  "usageMetadata": {
                    "promptTokenCount": 120,
                    "candidatesTokenCount": 30,
                    "totalTokenCount": 150
                  }
                }
                """;

        // Act
        AiResponse response = client.parseGeminiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getProvider()).isEqualTo("gemini");
        assertThat(response.getModel()).isEqualTo("gemini-1.5-flash");
        assertThat(response.getContent()).isEqualTo("xin chào");
        assertThat(response.getFinishReason()).isEqualTo("STOP");
        assertThat(response.getUsage()).isNotNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(120);
        assertThat(response.getUsage().getCompletionTokens()).isEqualTo(30);
        assertThat(response.getUsage().getTotalTokens()).isEqualTo(150);
    }

    @Test
    void parseGeminiBlockedContentMapsToContentBlockedFinishReason() {
        // Arrange: Gemini chặn nội dung, không có candidates
        String payload = """
                {
                  "promptFeedback": {"blockReason": "SAFETY"},
                  "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 0, "totalTokenCount": 10}
                }
                """;

        // Act
        AiResponse response = client.parseGeminiResponse(payload, "fallback-model");

        // Assert
        assertThat(response.getFinishReason()).isEqualTo("CONTENT_BLOCKED");
        assertThat(response.getContent()).isNull();
        assertThat(response.getUsage().getPromptTokens()).isEqualTo(10);
    }
}
