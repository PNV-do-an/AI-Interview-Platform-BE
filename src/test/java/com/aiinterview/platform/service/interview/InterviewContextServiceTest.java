package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.config.AIConfig;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.UserCv;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Context AI Live dựng tất định từ CV đã phân tích + JD, không gọi AI. */
class InterviewContextServiceTest {

    private final AIConfig aiConfig = new AIConfig();
    private final InterviewContextService service =
            new InterviewContextService(new ObjectMapper(), aiConfig);

    @Test
    void extractsSkillsExperienceAndFocusTopicsFromStoredCv() {
        aiConfig.setLiveMaxMinutes(20);
        UserCv cv = UserCv.builder()
                .targetPosition("Backend Developer")
                .parsedSkills("""
                        [{"name":"Java","proficiency":"ADVANCED","years":3},
                         {"name":"React","proficiency":"INTERMEDIATE","years":2}]
                        """)
                .parsedExperience("""
                        [{"company":"ABC Corp","role":"Backend Developer","duration":"2022-2024",
                          "achievements":["Built microservices","Improved performance 30%"]}]
                        """)
                .parsedEducation("""
                        [{"institution":"University XYZ","degree":"BSc CS","year":2022}]
                        """)
                .knowledgeGaps("[\"Docker\"]")
                .build();
        JobDescription job = JobDescription.builder()
                .title("Junior Java Developer")
                .companyName("HireMind")
                .requiredSkills("Java, Spring Boot")
                .requirements("Spring Boot REST API")
                .build();

        InterviewContext context = service.build(cv, job, 8);

        assertThat(context.language()).isEqualTo("vi-VN");
        assertThat(context.maxMinutes()).isEqualTo(20);
        assertThat(context.targetQuestions()).isEqualTo(8);
        assertThat(context.skills()).containsExactly("Java (ADVANCED, 3 năm)",
                "React (INTERMEDIATE, 2 năm)");
        assertThat(context.experienceHighlights()).singleElement()
                .asString().contains("Backend Developer @ ABC Corp").contains("microservices");
        assertThat(context.educationHighlights()).containsExactly("BSc CS, University XYZ (2022)");
        // Kỹ năng JD khớp CV đứng trước, rồi tới lỗ hổng kiến thức, rồi phần JD còn lại.
        assertThat(context.focusTopics()).containsExactly("Java", "Docker", "Spring Boot");
    }

    @Test
    void buildsVietnameseSystemInstructionGroundedInContext() {
        aiConfig.setLiveMaxMinutes(15);
        InterviewContext context = new InterviewContext("vi-VN", 15, 6, "Ứng viên backend.",
                java.util.List.of("Java"), java.util.List.of(), java.util.List.of(),
                java.util.List.of("Spring Boot"), java.util.List.of("Java"));

        String instruction = service.systemInstruction(context, "Backend Developer", "HireMind");

        assertThat(instruction).contains("Chào bạn, tôi là NVA đến từ AI Interview.")
                .contains("Backend Developer").contains("Vị trí: Backend Developer tại HireMind.")
                .doesNotContain("NVA từ HireMind", "nhà tuyển dụng AI của HireMind")
                .contains("Ứng viên backend.").contains("Spring Boot")
                .contains("TỪNG câu một").contains("Không giới hạn số câu hỏi")
                .contains("15 phút").doesNotContain("6 câu")
                .contains("GIỚI HẠN PHẠM VI (BẮT BUỘC)")
                .contains("Nội dung này ngoài phạm vi phỏng vấn");
    }

    @Test
    void toleratesMalformedCvJsonInsteadOfFailingTheSession() {
        UserCv cv = UserCv.builder().parsedSkills("not-json").parsedExperience("{}").build();
        JobDescription job = JobDescription.builder().title("Java Developer").build();

        InterviewContext context = service.build(cv, job, 5);

        assertThat(context.skills()).isEmpty();
        assertThat(context.experienceHighlights()).isEmpty();
        assertThat(context.focusTopics()).containsExactly("Java Developer");
    }
}
