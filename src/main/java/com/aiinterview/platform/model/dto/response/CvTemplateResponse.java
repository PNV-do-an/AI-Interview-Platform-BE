package com.aiinterview.platform.model.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CvTemplateResponse {
    private String id;
    private String name;
    private String description;
}