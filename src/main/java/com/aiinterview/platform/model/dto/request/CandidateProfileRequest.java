package com.aiinterview.platform.model.dto.request;

import com.aiinterview.platform.model.dto.CandidateCertificationDto;
import com.aiinterview.platform.model.dto.CandidateEducationDto;
import com.aiinterview.platform.model.dto.CandidateWorkExperienceDto;
import lombok.Data;

import java.util.List;

@Data
public class CandidateProfileRequest {

    /** Comma-separated skills */
    private String skills;

    private Integer experienceYears;

    private String summary;

    private String careerGoal;

    private String cvFileName;

    /** Null keeps the stored value; true/false updates it explicitly. */
    private Boolean openToWork;

    /** Null keeps the stored list; an empty list clears it. */
    private List<CandidateWorkExperienceDto> workExperiences;

    private List<CandidateEducationDto> educations;

    private List<CandidateCertificationDto> certifications;
}
