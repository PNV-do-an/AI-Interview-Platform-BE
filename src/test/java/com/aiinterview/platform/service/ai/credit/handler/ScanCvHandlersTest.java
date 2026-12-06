package com.aiinterview.platform.service.ai.credit.handler;

import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.model.dto.response.CvParseResponse;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.service.ai.credit.AiResponseValidator;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Hợp đồng prompt của 2 feature đọc CV: system = luật/schema (không chứa dữ liệu
 * người dùng, giống nhau giữa mọi attempt), user = dữ liệu thô (AC-METERING-05/09).
 *
 * <p>Feedback của lần thử trước do {@code AiExecutionTemplate} nối vào user message nên
 * handler <b>không</b> tự nối — test khẳng định đúng ranh giới đó.</p>
 */
class ScanCvHandlersTest {

    private static final String CV_TEXT = "NGUYEN VAN A - SECRET-CV-DATA\nJava 3 years, Spring Boot 2 years";
    private static final String PREVIOUS_ERROR = "Thiếu field 'skills' (phải là mảng)";

    private final AiResponseValidator validator = new AiResponseValidator(new ObjectMapper());
    private final ScanCvTextHandler textHandler = new ScanCvTextHandler(validator);
    private final ScanCvUploadHandler uploadHandler = new ScanCvUploadHandler(validator);

    @Test
    void featureCodesMatchSeededConfig() {
        // Assert: phải khớp feature_code trong ai_feature_config, nếu không khung không tìm thấy handler
        assertThat(textHandler.featureCode()).isEqualTo("SCAN_CV_TEXT");
        assertThat(uploadHandler.featureCode()).isEqualTo("SCAN_CV_UPLOAD");
    }

    @Test
    void systemPromptContainsNoCvDataAndIsStableAcrossAttempts() {
        // Act: attempt 1 (không feedback) và attempt 2 (có feedback lỗi)
        AiCompletionRequest first = textHandler.buildRequest(CV_TEXT, null);
        AiCompletionRequest retry = textHandler.buildRequest(CV_TEXT, PREVIOUS_ERROR);

        // Assert: system prompt là hằng số, không lộ dữ liệu CV
        assertThat(first.getSystemPrompt()).isNotBlank();
        assertThat(first.getSystemPrompt()).isEqualTo(retry.getSystemPrompt());
        assertThat(first.getSystemPrompt())
                .doesNotContain("SECRET-CV-DATA")
                .doesNotContain("NGUYEN VAN A")
                .contains("Analyze the following CV/resume");
    }

    @Test
    void userPromptCarriesOnlyRawCvTextFeedbackIsAppendedByTemplate() {
        // Act
        AiCompletionRequest first = textHandler.buildRequest(CV_TEXT, null);
        AiCompletionRequest retry = textHandler.buildRequest(CV_TEXT, PREVIOUS_ERROR);

        // Assert: dữ liệu thô nằm nguyên ở user message; feedback do khung nối nên ở đây chưa có
        assertThat(first.getUserPrompt()).isEqualTo(CV_TEXT);
        assertThat(retry.getUserPrompt()).isEqualTo(CV_TEXT);
        assertThat(first.getUserPrompt()).doesNotContain("Lần trước output không hợp lệ");
    }

    @Test
    void uploadHandlerUsesSameRulesAsTextHandler() {
        // Act
        AiCompletionRequest textRequest = textHandler.buildRequest(CV_TEXT, null);
        AiCompletionRequest uploadRequest = uploadHandler.buildRequest(CV_TEXT, null);

        // Assert: hai entry point chỉ khác feature_code, cùng luật/schema
        assertThat(uploadRequest.getSystemPrompt()).isEqualTo(textRequest.getSystemPrompt());
        assertThat(uploadRequest.getUserPrompt()).isEqualTo(textRequest.getUserPrompt());
    }

    @Test
    void parseMapsJsonIntoCvResponse() {
        // Arrange
        String json = """
                {
                  "skills": [{"name": "Java", "proficiency": "ADVANCED", "years": 3}],
                  "experience": [{"company": "ABC", "role": "Backend", "duration": "2022-2024",
                                  "achievements": ["Built microservices"]}],
                  "education": [{"institution": "XYZ", "degree": "BSc CS", "year": 2022}],
                  "suggested_positions": ["Java Backend Developer"],
                  "knowledge_gaps": ["Cloud Computing"]
                }
                """;

        // Act
        CvParseResponse parsed = textHandler.parse(response(json));

        // Assert
        assertThat(parsed.getSkills()).hasSize(1);
        assertThat(parsed.getSkills().get(0).getName()).isEqualTo("Java");
        assertThat(parsed.getSkills().get(0).getProficiency()).isEqualTo(ProficiencyLevel.ADVANCED);
        assertThat(parsed.getSkills().get(0).getYears()).isEqualTo(3);
        assertThat(parsed.getExperience().get(0).getAchievements()).containsExactly("Built microservices");
        assertThat(parsed.getEducation().get(0).getYear()).isEqualTo(2022);
        assertThat(parsed.getSuggestedPositions()).containsExactly("Java Backend Developer");
        assertThat(parsed.getKnowledgeGaps()).containsExactly("Cloud Computing");
    }

    @Test
    void parseFallsBackToIntermediateForUnknownProficiency() {
        // Arrange: provider trả proficiency không có trong enum
        String json = "{\"skills\": [{\"name\": \"Go\", \"proficiency\": \"GURU\", \"years\": 1}]}";

        // Act
        CvParseResponse parsed = textHandler.parse(response(json));

        // Assert: giữ nguyên hành vi cũ
        assertThat(parsed.getSkills().get(0).getProficiency()).isEqualTo(ProficiencyLevel.INTERMEDIATE);
    }

    @Test
    void parseRejectsMissingSkillsArrayWithConcreteMessage() {
        // Act & Assert: thông điệp cụ thể để lần thử sau nhận được phản hồi (AC-METERING-06)
        assertThatThrownBy(() -> textHandler.parse(response("{\"experience\": []}")))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("skills");
    }

    @Test
    void parseRejectsTooManySkillsKeepingOldLimit() {
        // Arrange: 31 phần tử, vượt giới hạn 30 của luật cũ
        String skills = IntStream.rangeClosed(1, 31)
                .mapToObj(i -> "{\"name\": \"Skill" + i + "\"}")
                .reduce((a, b) -> a + "," + b)
                .orElseThrow();
        String json = "{\"skills\": [" + skills + "]}";

        // Act & Assert
        assertThatThrownBy(() -> textHandler.parse(response(json)))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageContaining("30");
    }

    private static AiResponse response(String content) {
        return AiResponse.builder()
                .content(content)
                .finishReason(AiResponseValidator.FINISH_STOP)
                .build();
    }
}
