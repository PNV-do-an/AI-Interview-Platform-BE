package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.service.ai.credit.AiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Feature {@code EXTRACT_JD_SKILLS}: trích kỹ năng kỹ thuật từ JD (admin-only,
 * {@code chargeable=false} — chỉ ghi usage log chi phí thật, không trừ credit).
 *
 * <p>System = luật/schema (chuyển nguyên văn phần instruction của
 * {@code OpenAiClient.buildJdSkillPrompt}), user = JD thô.</p>
 */
@Component
@RequiredArgsConstructor
public class ExtractJdSkillsHandler implements AiFeatureHandler<List<String>> {

    public static final String FEATURE_CODE = "EXTRACT_JD_SKILLS";

    /** Hằng mặc định khi {@code ai_feature_config.system_prompt} chưa được cấu hình. */
    static final String DEFAULT_SYSTEM_PROMPT = """
            Extract the technical skills required by the following job description (JD).

            Return a JSON object with exactly one field:
            {
              "skills": ["Java", "Spring Boot", "MySQL", "REST API"]
            }

            Rules:
            - Only hard/technical skills (languages, frameworks, databases, tools, platforms).
            - No soft skills, no responsibilities, no years of experience.
            - Use short canonical names, e.g. "Spring Boot", "PostgreSQL", "AWS", "CI/CD".
            - At most 20 items, no duplicates.
            """;

    private final AiResponseValidator validator;

    @Override
    public String featureCode() {
        return FEATURE_CODE;
    }

    @Override
    public AiCompletionRequest buildRequest(Object input, String retryFeedback) {
        // Feedback được khung nối vào user prompt; handler không gửi lại JD trong system.
        return AiCompletionRequest.builder()
                .systemPrompt(DEFAULT_SYSTEM_PROMPT)
                .userPrompt(input == null ? "" : String.valueOf(input))
                .build();
    }

    @Override
    public List<String> parse(AiResponse response) {
        JsonNode node = validator.requireJsonObject(response);
        List<String> skills = new ArrayList<>();
        for (JsonNode item : node.path("skills")) {
            String text = item.asText().trim();
            if (!text.isEmpty()) {
                skills.add(text);
            }
        }
        if (skills.isEmpty()) {
            // Thông điệp cụ thể để lần thử sau nhận được phản hồi (AC-METERING-06).
            throw new AiInvalidOutputException("AI không trích xuất được kỹ năng nào từ JD");
        }
        return skills;
    }
}
