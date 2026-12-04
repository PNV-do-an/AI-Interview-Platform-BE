package com.aiinterview.platform.model.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * Dữ liệu form builder CV. Được serialize JSON vào {@code generated_cvs.data}
 * để FE nạp lại đúng cấu trúc thay vì parse text.
 */
@Data
public class CvBuilderData {

    @Size(max = 200)
    private String name;

    @Size(max = 200)
    private String email;

    @Size(max = 50)
    private String phone;

    @Size(max = 200)
    private String location;

    @Size(max = 200)
    private String title;

    @Size(max = 500)
    private String portfolio;

    @Size(max = 5000)
    private String summary;

    @Size(max = 5000)
    private String skills;

    @Valid
    private List<Experience> experiences = new ArrayList<>();

    @Valid
    private List<Education> education = new ArrayList<>();

    @Data
    public static class Experience {
        private String id;
        @Size(max = 200)
        private String role;
        @Size(max = 200)
        private String company;
        @Size(max = 100)
        private String period;
        @Size(max = 5000)
        private String details;
    }

    @Data
    public static class Education {
        private String id;
        @Size(max = 200)
        private String degree;
        @Size(max = 200)
        private String school;
        @Size(max = 100)
        private String period;
    }
}
