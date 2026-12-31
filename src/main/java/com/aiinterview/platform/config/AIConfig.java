package com.aiinterview.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "ai")
public class AIConfig {

    private String provider = "openai";
    private String apiKey;
    private String baseUrl = "https://api.openai.com/v1";
    private String model = "gpt-4o-mini";
    private String evalModel = "gpt-4o-mini";
    private String whisperModel = "whisper-1";
    private String ttsModel = "tts-1";
    private String ttsVoice = "alloy";
    private int maxTokens = 4096;
    private double temperature = 0.3;

    // Gemini Live voice interview (mode AI_LIVE). Key riêng vì Live API luôn là Gemini,
    // kể cả khi provider text đang là OpenAI.
    private String liveApiKey;
    private String liveApiBaseUrl = "https://generativelanguage.googleapis.com";
    private String liveModel = "gemini-4-live";
    private String liveVoice = "Aoede";
    private int liveMaxMinutes = 15;
    private int liveTokenTtlMinutes = 30;
    private int liveMaxOutputTokens = 300;
    private int liveMaxOffTopicStrikes = 3;
}