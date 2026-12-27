package com.aiinterview.platform.service.user.impl;

import com.aiinterview.platform.model.dto.request.CandidateProfileRequest;
import com.aiinterview.platform.model.dto.response.CandidateProfileResponse;
import com.aiinterview.platform.model.entity.CandidateProfile;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.repository.CandidateProfileRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.user.CandidateProfileService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class CandidateProfileServiceImpl implements CandidateProfileService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final CandidateProfileRepository profileRepository;
    private final UserRepository userRepository;

    @Override
    public CandidateProfileResponse getMyProfile() {
        User user = SecurityUtils.getCurrentUser(userRepository);
        return CandidateProfileResponse.from(profileRepository.findByUser(user).orElse(null));
    }

    @Override
    @Transactional
    public CandidateProfileResponse updateMyProfile(CandidateProfileRequest request) {
        User user = SecurityUtils.getCurrentUser(userRepository);
        CandidateProfile profile = profileRepository.findByUser(user)
                .orElseGet(() -> CandidateProfile.builder().user(user).build());
        profile.setSkills(request.getSkills());
        profile.setExperienceYears(request.getExperienceYears());
        profile.setSummary(request.getSummary());
        profile.setCareerGoal(request.getCareerGoal());
        if (request.getCvFileName() != null && !request.getCvFileName().isBlank()) {
            profile.setCvFileName(request.getCvFileName());
        }
        if (request.getOpenToWork() != null) {
            profile.setOpenToWork(request.getOpenToWork());
        }
        if (request.getWorkExperiences() != null) {
            profile.setWorkExperiences(writeList(request.getWorkExperiences()));
        }
        if (request.getEducations() != null) {
            profile.setEducations(writeList(request.getEducations()));
        }
        if (request.getCertifications() != null) {
            profile.setCertifications(writeList(request.getCertifications()));
        }
        return CandidateProfileResponse.from(profileRepository.save(profile));
    }

    private static String writeList(List<?> items) {
        List<?> clean = items.stream().filter(Objects::nonNull).toList();
        try {
            return JSON.writeValueAsString(clean);
        } catch (Exception e) {
            throw new IllegalArgumentException("Dữ liệu hồ sơ không hợp lệ", e);
        }
    }
}
