package com.aiinterview.platform.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CandidateEducationDto {

    /** Degree or major, e.g. "Cử nhân Công nghệ thông tin". */
    private String degree;

    /** School or university name. */
    private String school;

    /** Study period as the candidate typed it, e.g. "2016 - 2020". */
    private String period;

    /** Optional note such as GPA or honours. */
    private String description;
}
