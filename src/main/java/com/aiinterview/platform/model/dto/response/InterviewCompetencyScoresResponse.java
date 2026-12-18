package com.aiinterview.platform.model.dto.response;

/** Per-candidate averages from saved interview rubric reports. Null means no score exists. */
public record InterviewCompetencyScoresResponse(
        Integer chuyenMon,
        Integer duAn,
        Integer tuDuy,
        Integer truyenDat) {
    public InterviewCompetencyScoresResponse(Double chuyenMon, Double duAn, Double tuDuy, Double truyenDat) {
        this(round(chuyenMon), round(duAn), round(tuDuy), round(truyenDat));
    }

    private static Integer round(Double value) {
        return value == null ? null : (int) Math.round(value);
    }
}
