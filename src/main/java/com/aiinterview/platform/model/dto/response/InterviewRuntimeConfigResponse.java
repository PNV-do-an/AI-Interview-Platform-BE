package com.aiinterview.platform.model.dto.response;

import lombok.Builder;
import lombok.Data;

/** GET /api/v1/mock-interviews/config — tham số AI Interview admin đang áp cho ứng viên. */
@Data
@Builder
public class InterviewRuntimeConfigResponse {

    private boolean interviewEnabled;
    private int defaultQuestionCount;
    private int maxAnswerSeconds;
    private boolean sttEnabled;
    /** Max minutes for one AI_LIVE call from the candidate's current package. */
    private int liveMaxMinutes;
}
