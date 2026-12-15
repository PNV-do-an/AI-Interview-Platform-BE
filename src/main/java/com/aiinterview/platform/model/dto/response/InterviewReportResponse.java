package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.entity.InterviewReport;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class InterviewReportResponse {

    private Long id;
    private Long sessionId;
    private Integer chuyenMon;
    private Integer duAn;
    private Integer tuDuy;
    private Integer truyenDat;
    private Integer mucKhop;
    /** Trung bình cộng 5 chiều, BE làm tròn — không phải value client gửi lên. */
    private Integer overallScore;
    private String strengths;
    private String improvements;
    private String rubricVersion;
    private LocalDateTime createdAt;
    private String source;
    private String status;
    private com.fasterxml.jackson.databind.JsonNode evaluations;

    private static com.fasterxml.jackson.databind.JsonNode parse(String json) {
        if (json == null) return null;
        try { return new com.fasterxml.jackson.databind.ObjectMapper().readTree(json); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Invalid stored report evaluations", e);
        }
    }

    public static InterviewReportResponse from(InterviewReport r) {
        return InterviewReportResponse.builder()
                .source(r.getSource()).status(r.getStatus()).evaluations(parse(r.getEvaluationsJson()))
                .id(r.getId())
                .sessionId(r.getSession().getId())
                .chuyenMon(r.getChuyenMon())
                .duAn(r.getDuAn())
                .tuDuy(r.getTuDuy())
                .truyenDat(r.getTruyenDat())
                .mucKhop(r.getMucKhop())
                .overallScore(r.getOverallScore())
                .strengths(r.getStrengths())
                .improvements(r.getImprovements())
                .rubricVersion(r.getRubricVersion())
                .createdAt(r.getCreatedAt())
                .build();
    }
}
