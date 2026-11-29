package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.GeneratedCvGenerateRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.dto.response.GeneratedCvResponse;
import com.aiinterview.platform.model.entity.CandidateProfile;
import com.aiinterview.platform.model.entity.GeneratedCv;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.repository.CandidateProfileRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.CvAiEngine;
import com.aiinterview.platform.service.document.GeneratedCvService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GeneratedCvServiceImpl implements GeneratedCvService {

    private static final List<CvTemplateResponse> TEMPLATES = List.of(
            new CvTemplateResponse("modern", "Modern", "Bố cục hiện đại, phù hợp IT/Startup"),
            new CvTemplateResponse("classic", "Classic", "Bố cục cổ điển, trang trọng"),
            new CvTemplateResponse("minimal", "Minimal", "Gọn nhẹ, tập trung nội dung")
    );

    private final GeneratedCvRepository generatedCvRepository;
    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;
    private final JobDescriptionRepository jobRepository;
    private final CandidateProfileRepository candidateProfileRepository;
    private final CvAiEngine cvAiEngine;

    @Override
    public List<CvTemplateResponse> getTemplates() {
        return TEMPLATES;
    }

    @Override
    public List<CvTemplateResponse> listTemplates() {
        return getTemplates();
    }

    @Override
    @Transactional
    public GeneratedCvResponse generate(User candidate, GeneratedCvGenerateRequest request) {
        if (request == null || request.getTemplateId() == null || request.getTemplateId().isBlank()) {
            throw new BadRequestException("templateId không được để trống");
        }
        String templateId = request.getTemplateId().trim().toLowerCase();
        if (TEMPLATES.stream().noneMatch(t -> t.getId().equals(templateId))) {
            throw new BadRequestException("Template không tồn tại");
        }

        List<String> skills = List.of();
        Integer experienceYears = null;
        UserCv cv = null;
        if (request.getCvId() != null) {
            cv = userCvRepository.findById(request.getCvId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy CV"));
            if (!cv.getUser().getId().equals(candidate.getId())) {
                throw new BadRequestException("Bạn không có quyền sử dụng CV này");
            }
            skills = userSkillRepository.findByCvId(cv.getId()).stream()
                    .map(UserSkill::getSkillName)
                    .toList();
        }

        JobDescription job = null;
        if (request.getJobId() != null) {
            job = jobRepository.findByIdAndDeletedAtIsNull(request.getJobId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin tuyển dụng"));
        }

        if (cv == null) {
            CvAiEngine.CvAnalysis analysis = cvAiEngine.analyze(
                    candidate.getFullName() + "\n" + (candidate.getEmail() != null ? candidate.getEmail() : ""));
            skills = analysis.skills();
        }

        Integer years = experienceYears;
        if (years == null) {
            years = candidateProfileRepository.findByUser(candidate)
                    .map(p -> p.getExperienceYears() > 0 ? p.getExperienceYears() : null)
                    .orElse(null);
        }

        List<String> matched = cvAiEngine.matchJob(skills, job);
        String content = cvAiEngine.generateCv(candidate, templateId, skills, years, job, matched);

        String title = request.getTitle();
        if (title == null || title.isBlank()) {
            title = "CV - " + candidate.getFullName();
        }

        GeneratedCv saved = generatedCvRepository.save(GeneratedCv.builder()
                .candidate(candidate)
                .templateId(templateId)
                .title(title)
                .content(content)
                .build());

        GeneratedCvResponse response = toResponse(saved);
        if (job != null) {
            response.setJobId(job.getId());
            response.setJobTitle(job.getTitle());
            response.setCompanyName(job.getCompanyName());
        }
        return response;
    }

    @Override
    public GeneratedCvResponse generateCv(User candidate, GeneratedCvGenerateRequest request) {
        return generate(candidate, request);
    }

    @Override
    public GeneratedCvResponse create(User candidate, GeneratedCvGenerateRequest request) {
        return generate(candidate, request);
    }

    @Override
    public GeneratedCvResponse build(User candidate, GeneratedCvGenerateRequest request) {
        return generate(candidate, request);
    }

    @Override
    @Transactional(readOnly = true)
    public List<GeneratedCvResponse> getMyCvs(User candidate) {
        return generatedCvRepository.findByCandidateOrderByUpdatedAtDesc(candidate).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public GeneratedCvResponse getCv(User candidate, Long id) {
        return toResponse(ownCv(candidate, id));
    }

    @Override
    @Transactional
    public GeneratedCvResponse updateContent(User candidate, Long id, String content) {
        if (content == null || content.isBlank()) {
            throw new BadRequestException("Nội dung CV không được để trống");
        }
        GeneratedCv cv = ownCv(candidate, id);
        cv.setContent(content);
        return toResponse(generatedCvRepository.save(cv));
    }

    @Override
    @Transactional
    public void delete(User candidate, Long id) {
        generatedCvRepository.delete(ownCv(candidate, id));
    }

    private GeneratedCv ownCv(User candidate, Long id) {
        GeneratedCv cv = generatedCvRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy CV đã tạo"));
        if (!cv.getCandidate().getId().equals(candidate.getId())) {
            throw new BadRequestException("Bạn không có quyền truy cập CV này");
        }
        return cv;
    }

    private GeneratedCvResponse toResponse(GeneratedCv cv) {
        return GeneratedCvResponse.builder()
                .id(cv.getId())
                .templateId(cv.getTemplateId())
                .title(cv.getTitle())
                .content(cv.getContent())
                .createdAt(cv.getCreatedAt())
                .updatedAt(cv.getUpdatedAt())
                .build();
    }
}