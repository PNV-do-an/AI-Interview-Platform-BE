package com.aiinterview.platform.service.interview;

import com.aiinterview.platform.model.entity.InterviewAnswer;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiLiveReportServiceTest {

    private final AiLiveReportService service =
            new AiLiveReportService(mock(AiExecutionTemplate.class), new ObjectMapper());

    @Test
    void buildPromptIncludesOffTopicBehaviorNoteWhenOffTopicCountIsPositive() {
        InterviewContext ctx = new InterviewContext("vi-VN", 15, 5, "Ứng viên backend",
                List.of("Java"), List.of(), List.of(), List.of("Spring Boot"), List.of("Java"));
        InterviewAnswer valid = InterviewAnswer.builder()
                .questionIndex(0)
                .question("Hãy giới thiệu kinh nghiệm Spring Boot của bạn.")
                .answerText("Tôi đã xây dựng REST API với Spring Boot và PostgreSQL trong 2 năm.")
                .build();

        String prompt = service.buildPrompt(ctx, "Backend Developer", List.of(valid), 2);

        assertThat(prompt)
                .contains("Lưu ý về tác phong phỏng vấn")
                .contains("2 lượt nói/hỏi lệch khỏi phạm vi phỏng vấn")
                .contains("truyenDat")
                .contains("mucKhop")
                .contains("improvements");
    }

    @Test
    void buildPromptOmitsOffTopicNoteWhenOffTopicCountIsZero() {
        InterviewContext ctx = new InterviewContext("vi-VN", 15, 5, "Ứng viên backend",
                List.of("Java"), List.of(), List.of(), List.of("Spring Boot"), List.of("Java"));
        InterviewAnswer valid = InterviewAnswer.builder()
                .questionIndex(0)
                .question("Hãy giới thiệu kinh nghiệm Spring Boot của bạn.")
                .answerText("Tôi đã xây dựng REST API với Spring Boot và PostgreSQL.")
                .build();

        String prompt = service.buildPrompt(ctx, "Backend Developer", List.of(valid), 0);

        assertThat(prompt).doesNotContain("Lưu ý về tác phong phỏng vấn");
    }
}
