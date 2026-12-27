package com.aiinterview.platform.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CandidateWorkExperienceDto {

    /** Job title, e.g. "Senior Frontend Engineer". */
    private String role;

    /** Company or organisation name. */
    private String company;

    /** Start period as the candidate typed it, e.g. "01/2023". */
    private String startDate;

    /** End period; empty means the candidate still works here. */
    private String endDate;

    /** Short description of responsibilities and measurable results. */
    private String description;
}
