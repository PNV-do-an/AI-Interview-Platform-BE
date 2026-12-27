package com.aiinterview.platform.model.dto.response;

import com.aiinterview.platform.model.dto.CandidateCertificationDto;
import com.aiinterview.platform.model.dto.CandidateEducationDto;
import com.aiinterview.platform.model.dto.CandidateWorkExperienceDto;
import com.aiinterview.platform.model.entity.CandidateProfile;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class CandidateProfileResponse {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Long id;
    private String skills;
    private Integer experienceYears;
    private String summary;
    private String careerGoal;
    private String cvFileName;
    private Boolean openToWork;
    private Integer profileViews;
    private List<CandidateWorkExperienceDto> workExperiences;
    private List<CandidateEducationDto> educations;
    private List<CandidateCertificationDto> certifications;
    private LocalDateTime updatedAt;

    public static CandidateProfileResponse from(CandidateProfile profile) {
        if (profile == null) {
            return null;
        }
        return CandidateProfileResponse.builder()
                .id(profile.getId())
                .skills(profile.getSkills())
                .experienceYears(profile.getExperienceYears())
                .summary(profile.getSummary())
                .careerGoal(profile.getCareerGoal())
                .cvFileName(profile.getCvFileName())
                .openToWork(profile.getOpenToWork() == null || profile.getOpenToWork())
                .profileViews(profile.getProfileViews() == null ? 0 : profile.getProfileViews())
                .workExperiences(readList(profile.getWorkExperiences(),
                        new TypeReference<List<CandidateWorkExperienceDto>>() {}))
                .educations(readList(profile.getEducations(),
                        new TypeReference<List<CandidateEducationDto>>() {}))
                .certifications(readList(profile.getCertifications(),
                        new TypeReference<List<CandidateCertificationDto>>() {}))
                .updatedAt(profile.getUpdatedAt())
                .build();
    }

    private static <T> List<T> readList(String raw, TypeReference<List<T>> type) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<T> parsed = JSON.readValue(raw, type);
            return parsed == null ? List.of() : parsed;
        } catch (Exception invalid) {
            // Corrupt legacy value must not break the whole profile screen.
            return List.of();
        }
    }
}
