package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * Phần dùng chung của hai feature đọc CV ({@code SCAN_CV_UPLOAD}/{@code SCAN_CV_TEXT}).
 *
 * <p>System prompt là <b>luật + schema</b>, chuyển nguyên văn phần hướng dẫn trước đây
 * nằm trong {@code OpenAiClient.buildCvAnalysisPrompt} (bỏ dòng {@code CV Content:});
 * dữ liệu CV thô luôn nằm ở message {@code user} (AC-METERING-09).</p>
 */
@Slf4j
final class CvScanHandlerSupport {

    /** Giới hạn giữ nguyên như luật cũ trong {@code OpenAiClient.validateCvNode}. */
    private static final int MAX_SKILLS = 30;
    private static final int MAX_EXPERIENCE = 20;
    private static final int MAX_EDUCATION = 10;

    /** Hằng mặc định khi {@code ai_feature_config.system_prompt} chưa được cấu hình. */
    static final String DEFAULT_SYSTEM_PROMPT = """
            Analyze the following CV/resume and extract structured information.

            Return a JSON object with exactly these fields:
            {
              "skills": [
                {"name": "Java", "proficiency": "ADVANCED", "years": 3},
                {"name": "Spring Boot", "proficiency": "INTERMEDIATE", "years": 2}
              ],
              "experience": [
                {
                  "company": "ABC Corp",
                  "role": "Backend Developer",
                  "duration": "2022-2024",
                  "achievements": ["Built microservices", "Improved performance 30%"]
                }
              ],
              "education": [
                {"institution": "University XYZ", "degree": "BSc CS", "year": 2022}
              ],
              "suggested_positions": [
                "Java Backend Developer",
                "Full Stack Developer",
                "Software Engineer"
              ],
              "knowledge_gaps": [
                "Cloud Computing",
                "System Design"
              ]
            }
            """;

    private CvScanHandlerSupport() {
    }

    /** Request chỉ chứa dữ liệu thô; model/limit do khung lấy từ cấu hình server. */
    static AiCompletionRequest request(Object input) {
        return AiCompletionRequest.builder()
                // Fallback khi DB thiếu system_prompt; khung sẽ thay bằng cấu hình nếu có.
                .systemPrompt(DEFAULT_SYSTEM_PROMPT)
                .userPrompt(asText(input))
                .build();
    }

    /**
     * Parse JSON của CV và áp đúng luật validate cũ.
     *
     * @throws AiInvalidOutputException khi JSON sai/rỗng hoặc vi phạm giới hạn
     */
    static CvParseResponse parse(AiResponseValidator validator, AiResponse response) {
        JsonNode node = validator.requireJsonObject(response);
        validate(node);
        return map(node);
    }

    private static void validate(JsonNode node) {
        if (!node.path("skills").isArray()) {
            throw new AiInvalidOutputException("Thiếu field 'skills' (phải là mảng)");
        }
        if (node.path("skills").size() > MAX_SKILLS) {
            throw new AiInvalidOutputException("Danh sách skills vượt giới hạn " + MAX_SKILLS);
        }
        if (node.path("experience").isArray() && node.path("experience").size() > MAX_EXPERIENCE) {
            throw new AiInvalidOutputException("Danh sách experience vượt giới hạn " + MAX_EXPERIENCE);
        }
        if (node.path("education").isArray() && node.path("education").size() > MAX_EDUCATION) {
            throw new AiInvalidOutputException("Danh sách education vượt giới hạn " + MAX_EDUCATION);
        }
    }

    private static CvParseResponse map(JsonNode node) {
        List<CvParseResponse.SkillData> skills = new ArrayList<>();
        for (JsonNode item : node.path("skills")) {
            String name = item.path("name").asText().trim();
            if (name.isEmpty()) {
                continue;
            }
            Integer years = item.path("years").isMissingNode() || item.path("years").isNull()
                    ? 0 : item.path("years").asInt();
            skills.add(CvParseResponse.SkillData.builder()
                    .name(name)
                    .proficiency(parseProficiency(item.path("proficiency").asText()))
                    .years(years)
                    .build());
        }

        List<CvParseResponse.ExperienceData> experience = new ArrayList<>();
        for (JsonNode item : node.path("experience")) {
            experience.add(CvParseResponse.ExperienceData.builder()
                    .company(item.path("company").asText())
                    .role(item.path("role").asText())
                    .duration(item.path("duration").asText())
                    .achievements(toStringList(item.path("achievements")))
                    .build());
        }

        List<CvParseResponse.EducationData> education = new ArrayList<>();
        for (JsonNode item : node.path("education")) {
            Integer year = item.path("year").isMissingNode() || item.path("year").isNull()
                    ? null : item.path("year").asInt();
            education.add(CvParseResponse.EducationData.builder()
                    .institution(item.path("institution").asText())
                    .degree(item.path("degree").asText())
                    .year(year)
                    .build());
        }

        return CvParseResponse.builder()
                .skills(skills)
                .experience(experience)
                .education(education)
                .suggestedPositions(toStringList(node.path("suggested_positions")))
                .knowledgeGaps(toStringList(node.path("knowledge_gaps")))
                .build();
    }

    private static List<String> toStringList(JsonNode node) {
        List<String> result = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                String text = item.asText().trim();
                if (!text.isEmpty()) {
                    result.add(text);
                }
            }
        }
        return result;
    }

    private static ProficiencyLevel parseProficiency(String raw) {
        if (raw == null || raw.isBlank()) {
            return ProficiencyLevel.INTERMEDIATE;
        }
        try {
            return ProficiencyLevel.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Proficiency không hợp lệ '{}', dùng INTERMEDIATE mặc định", raw);
            return ProficiencyLevel.INTERMEDIATE;
        }
    }

    private static String asText(Object input) {
        return input == null ? "" : String.valueOf(input);
    }
}
