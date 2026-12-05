package com.aiinterview.platform.model.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Admin khai báo taxonomy subtopic cho một skill (spec 2026-11-24 §7.9).
 * Row được upsert theo cặp (skill_key, subtopic_key) chuẩn hoá bằng {@code SkillKeys.normalize};
 * row cũ đang được {@code question_set} tham chiếu KHÔNG bị xoá.
 */
@Data
public class SubtopicUpdateRequest {

    @NotEmpty(message = "subtopics không được để trống")
    @Valid
    private List<Item> subtopics;

    @Data
    public static class Item {

        @NotBlank(message = "key không được để trống")
        @Size(max = 100, message = "key tối đa 100 ký tự")
        private String key;

        @NotBlank(message = "name không được để trống")
        @Size(max = 120, message = "name tối đa 120 ký tự")
        private String name;
    }
}
