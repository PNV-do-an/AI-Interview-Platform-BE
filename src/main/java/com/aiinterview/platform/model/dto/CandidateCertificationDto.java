package com.aiinterview.platform.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CandidateCertificationDto {

    /** Certificate name, e.g. "AWS Certified Developer – Associate". */
    private String name;

    /** Issuing organisation, e.g. "Amazon". */
    private String issuer;

    /** Issue year or date as the candidate typed it, e.g. "2023". */
    private String issuedAt;
}
