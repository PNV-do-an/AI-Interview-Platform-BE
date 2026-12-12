package com.aiinterview.platform.service.ai;

import com.aiinterview.platform.common.exception.AIServiceException;
import com.aiinterview.platform.common.exception.AiInvalidOutputException;
import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.AiCreditHeaders;
import com.aiinterview.platform.model.dto.request.EvaluateFreeInterviewRequest;
import com.aiinterview.platform.model.dto.request.FreeInterviewTurn;
import com.aiinterview.platform.model.dto.request.GenerateQuestionRequest;
import com.aiinterview.platform.model.dto.response.EvaluateFreeInterviewResponse;
import com.aiinterview.platform.model.dto.response.GenerateQuestionResponse;
import com.aiinterview.platform.model.dto.response.TranscribeAudioResponse;
import com.aiinterview.platform.service.ai.credit.AiExecutionTemplate;
import com.aiinterview.platform.service.ai.credit.DelegatingAiFeatureHandler;
import com.aiinterview.platform.service.ai.credit.model.AiCompletionRequest;
import com.aiinterview.platform.service.ai.credit.model.AiExecutionResult;
import com.aiinterview.platform.service.ai.credit.model.AiResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class FreeInterviewAssistantService {

    public static final String RUBRIC_VERSION = "free-mvp-2026-11";
    private static final List<String> RUBRIC_DIMENSIONS =
            List.of("chuyenMon", "duAn", "tuDuy", "truyenDat", "mucKhop");

    private final AiExecutionTemplate aiExecutionTemplate;
    private final ObjectMapper objectMapper;

    private record AudioInput(byte[] data, String filename) {}

    public GenerateQuestionResponse generateQuestion(GenerateQuestionRequest request) {
        return executeJson("AI_INTERVIEW_QUESTION", request, buildQuestionPrompt(request), this::parseQuestion);
    }

    private GenerateQuestionResponse parseQuestion(JsonNode node) {
        JsonNode question = node.path("questionText");
        if (!question.isTextual() || question.asText().isBlank()) {
            throw new AiInvalidOutputException("questionText must be a non-empty string");
        }
        return new GenerateQuestionResponse(question.asText().trim());
    }

    public TranscribeAudioResponse transcribe(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("File âm thanh không được để trống");
        }
        String filename = file.getOriginalFilename() == null ? "audio.webm" : file.getOriginalFilename();
        AiExecutionResult<TranscribeAudioResponse> result = aiExecutionTemplate.execute(
                "AI_INTERVIEW_TRANSCRIBE", new AudioInput(file.getBytes(), filename),
                AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                new DelegatingAiFeatureHandler<>("AI_INTERVIEW_TRANSCRIBE",
                        (input, retry) -> {
                            AudioInput audio = (AudioInput) input;
                            return AiCompletionRequest.builder().userPrompt("")
                                    .audioData(audio.data()).audioFilename(audio.filename()).build();
                        }, response -> {
                            if (response.getContent() == null || response.getContent().isBlank()) {
                                throw new AIServiceException("Khong nhan dang duoc noi dung noi");
                            }
                            return new TranscribeAudioResponse(response.getContent().trim());
                        }));
        String text = result.getValue().text();
        if (text == null || text.isBlank()) {
            throw new AIServiceException("Không nhận dạng được nội dung nói");
        }
        return new TranscribeAudioResponse(text.trim());
    }

    public EvaluateFreeInterviewResponse evaluate(EvaluateFreeInterviewRequest request) {
        return executeJson("AI_INTERVIEW_EVALUATE", request, buildEvaluatePrompt(request), this::parseEvaluation);
    }

    private EvaluateFreeInterviewResponse parseEvaluation(JsonNode node) {
        Map<String, Integer> rubric = new LinkedHashMap<>();
        for (String dim : RUBRIC_DIMENSIONS) {
            JsonNode score = node.path(dim);
            if (!score.isIntegralNumber() || !score.canConvertToInt()
                    || score.intValue() < 0 || score.intValue() > 100) {
                throw new AiInvalidOutputException(dim + " must be an integer from 0 to 100");
            }
            rubric.put(dim, score.intValue());
        }
        return new EvaluateFreeInterviewResponse(rubric, node.path("strengths").asText("").trim(),
                node.path("improvements").asText("").trim(), RUBRIC_VERSION);
    }

    private <T> T executeJson(String featureCode, Object input, String prompt,
                              java.util.function.Function<JsonNode, T> parser) {
        AiExecutionResult<T> result = aiExecutionTemplate.execute(featureCode, input,
                AiCreditHeaders.currentRequestId(), AiCreditHeaders.currentIdempotencyKey(),
                new DelegatingAiFeatureHandler<>(featureCode,
                        (ignored, retry) -> AiCompletionRequest.builder()
                                .userPrompt(prompt + (retry == null ? "" : "\n\nPrevious validation error: " + retry))
                                .responseFormat("json_object").build(),
                        response -> parser.apply(parseJson(response))));
        return result.getValue();
    }

    private JsonNode parseJson(AiResponse response) {
        JsonNode node;
        try {
            node = objectMapper.readTree(response.getContent());
        } catch (Exception e) {
            throw new AiInvalidOutputException("AI response must be valid JSON");
        }
        if (node == null || !node.isObject()) {
            throw new AiInvalidOutputException("AI response must be a JSON object");
        }
        return node;
    }

    private String buildQuestionPrompt(GenerateQuestionRequest request) {
        StringBuilder history = new StringBuilder();
        if (request.history() != null) {
            for (FreeInterviewTurn turn : request.history()) {
                if (turn.questionText() != null && !turn.questionText().isBlank()) {
                    history.append("Interviewer: ").append(turn.questionText().trim()).append("\n");
                }
                if (turn.answerText() != null && !turn.answerText().isBlank()) {
                    history.append("Candidate: ").append(turn.answerText().trim()).append("\n");
                }
            }
        }
        return """
                You are an experienced, friendly human interviewer conducting a real job interview.
                Job title: %s
                Job description: %s
                Candidate CV: %s
                Conversation so far:
                %s

                Task: Generate the next interview question.
                Rules:
                - Base the question on the job description and candidate CV.
                - Adapt to the candidate's previous answer: if it is short or vague, ask a clarifying follow-up;
                  if it is strong, ask a deeper or scenario-based question.
                - Sound natural and conversational, like a human interviewer.
                - Do not repeat or rephrase a previous question.
                - Keep it concise: one question, at most two sentences.
                - If the interview already has enough information, ask a final closing question.
                Return JSON only with exactly one field:
                {"questionText":"..."}
                No markdown, no extra fields.
                """.formatted(
                safe(request.jobTitle()),
                safe(request.jdText()),
                safe(request.cvText()),
                history.toString().isBlank() ? "(none)" : history.toString());
    }

    private String buildEvaluatePrompt(EvaluateFreeInterviewRequest request) {
        StringBuilder transcript = new StringBuilder();
        if (request.transcript() != null) {
            for (FreeInterviewTurn turn : request.transcript()) {
                transcript.append("Q: ").append(safe(turn.questionText())).append("\n");
                transcript.append("A: ").append(safe(turn.answerText())).append("\n\n");
            }
        }
        return """
                Evaluate the candidate's interview answers and return JSON only:
                {
                  "chuyenMon": 0-100 integer,
                  "duAn": 0-100 integer,
                  "tuDuy": 0-100 integer,
                  "truyenDat": 0-100 integer,
                  "mucKhop": 0-100 integer,
                  "strengths": "short text",
                  "improvements": "short text"
                }
                Job title: %s
                Job description: %s
                Transcript:
                %s
                Rules: scores must be integers 0..100; no markdown; no extra fields.
                """.formatted(
                safe(request.jobTitle()),
                safe(request.jdText()),
                transcript.toString().isBlank() ? "(empty)" : transcript.toString());
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
