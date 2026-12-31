package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.config.AIConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GeminiLiveTokenServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void buildSetupIncludesMaxOutputTokensWhenConfigured() {
        AIConfig config = new AIConfig();
        config.setLiveVoice("Aoede");
        config.setLiveMaxOutputTokens(250);
        GeminiLiveTokenService service = new GeminiLiveTokenService(config, new ObjectMapper());

        Map<String, Object> setup = service.buildSetup("gemini-4-live", "System prompt");
        Map<String, Object> generationConfig = (Map<String, Object>) setup.get("generationConfig");

        assertThat(setup.get("model")).isEqualTo("models/gemini-4-live");
        assertThat(generationConfig.get("maxOutputTokens")).isEqualTo(250);
        assertThat(generationConfig.get("responseModalities")).isEqualTo(java.util.List.of("AUDIO"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void buildSetupOmitsMaxOutputTokensWhenDisabled() {
        AIConfig config = new AIConfig();
        config.setLiveMaxOutputTokens(0);
        GeminiLiveTokenService service = new GeminiLiveTokenService(config, new ObjectMapper());

        Map<String, Object> setup = service.buildSetup("gemini-4-live", "System prompt");
        Map<String, Object> generationConfig = (Map<String, Object>) setup.get("generationConfig");

        assertThat(generationConfig).doesNotContainKey("maxOutputTokens");
    }
}
