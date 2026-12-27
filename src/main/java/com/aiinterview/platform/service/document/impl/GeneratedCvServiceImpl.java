package com.aiinterview.platform.service.document.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.request.CvBuilderData;
import com.aiinterview.platform.model.dto.request.GeneratedCvGenerateRequest;
import com.aiinterview.platform.model.dto.request.GeneratedCvSaveRequest;
import com.aiinterview.platform.model.dto.response.CvTemplateResponse;
import com.aiinterview.platform.model.dto.response.GeneratedCvResponse;
import com.aiinterview.platform.model.entity.CandidateProfile;
import com.aiinterview.platform.model.entity.CvTemplate;
import com.aiinterview.platform.model.entity.GeneratedCv;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.repository.CandidateProfileRepository;
import com.aiinterview.platform.model.repository.CvTemplateRepository;
import com.aiinterview.platform.model.repository.GeneratedCvRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.ai.CvAiEngine;
import com.aiinterview.platform.service.document.GeneratedCvService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class GeneratedCvServiceImpl implements GeneratedCvService {

    private static final List<CvTemplate> DEFAULT_TEMPLATES = List.of(
            CvTemplate.builder().id("classic").name("Classic")
                    .description("Bố cục cổ điển, trang trọng").layoutKey("classic").active(true).sortOrder(10).build(),
            CvTemplate.builder().id("modern").name("Modern")
                    .description("Bố cục hiện đại, phù hợp IT/Startup").layoutKey("modern").active(true).sortOrder(20).build(),
            CvTemplate.builder().id("minimal").name("Minimal")
                    .description("Gọn nhẹ, tập trung nội dung").layoutKey("minimal").active(true).sortOrder(30).build(),
            CvTemplate.builder().id("editorial").name("Editorial")
                    .description("Phong cách tạp chí").layoutKey("editorial").active(true).sortOrder(40).build(),
            CvTemplate.builder().id("sidebar").name("Sidebar")
                    .description("Bố cục hai cột").layoutKey("sidebar").active(true).sortOrder(50).build(),
            CvTemplate.builder().id("executive").name("Executive")
                    .description("Trang nhã, chuyên nghiệp").layoutKey("executive").active(true).sortOrder(60).build()
    );

    private final GeneratedCvRepository generatedCvRepository;
    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;
    private final JobDescriptionRepository jobRepository;
    private final CandidateProfileRepository candidateProfileRepository;
    private final CvTemplateRepository cvTemplateRepository;
    private final CvAiEngine cvAiEngine;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional(readOnly = true)
    public List<CvTemplateResponse> getTemplates() {
        List<CvTemplate> templates = cvTemplateRepository.findByActiveTrueOrderBySortOrderAscNameAsc();
        return toTemplateResponses(templates.isEmpty() ? DEFAULT_TEMPLATES : templates);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CvTemplateResponse> listTemplates() {
        List<CvTemplate> templates = cvTemplateRepository.findAllByOrderBySortOrderAscNameAsc();
        return toTemplateResponses(templates.isEmpty() ? DEFAULT_TEMPLATES : templates);
    }

    @Override
    @Transactional
    public GeneratedCvResponse generate(User candidate, GeneratedCvGenerateRequest request) {
        if (request == null || request.getTemplateId() == null || request.getTemplateId().isBlank()) {
            throw new BadRequestException("templateId không được để trống");
        }
        CvTemplate template = requireActiveTemplate(request.getTemplateId());
        String templateId = template.getId();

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
    @Transactional
    public GeneratedCvResponse saveDraft(User candidate, GeneratedCvSaveRequest request) {
        validateSaveRequest(request);
        CvTemplate template = requireActiveTemplate(request.getTemplateId());
        CvBuilderData data = request.getData();

        GeneratedCv saved = generatedCvRepository.save(GeneratedCv.builder()
                .candidate(candidate)
                .templateId(template.getId())
                .title(resolveTitle(request.getTitle(), data, candidate))
                .content(renderDraftContent(data))
                .data(writeData(data))
                .build());
        return toResponse(saved);
    }

    @Override
    @Transactional
    public GeneratedCvResponse updateDraft(User candidate, Long id, GeneratedCvSaveRequest request) {
        validateSaveRequest(request);
        GeneratedCv cv = ownCv(candidate, id);
        CvTemplate template = requireActiveTemplate(request.getTemplateId());
        CvBuilderData data = request.getData();

        cv.setTemplateId(template.getId());
        cv.setTitle(resolveTitle(request.getTitle(), data, candidate));
        cv.setContent(renderDraftContent(data));
        cv.setData(writeData(data));
        return toResponse(generatedCvRepository.save(cv));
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

    private void validateSaveRequest(GeneratedCvSaveRequest request) {
        if (request == null || request.getData() == null) {
            throw new BadRequestException("Dữ liệu CV không được để trống");
        }
        if (request.getTemplateId() == null || request.getTemplateId().isBlank()) {
            throw new BadRequestException("templateId không được để trống");
        }
    }

    private CvTemplate requireActiveTemplate(String templateId) {
        String key = templateId.trim().toLowerCase(Locale.ROOT);
        CvTemplate template = cvTemplateRepository.findById(key)
                .orElseGet(() -> {
                    if (cvTemplateRepository.count() == 0) {
                        return DEFAULT_TEMPLATES.stream()
                                .filter(t -> t.getId().equals(key))
                                .findFirst()
                                .orElse(null);
                    }
                    return null;
                });
        if (template == null) {
            throw new BadRequestException("Template không tồn tại");
        }
        if (!Boolean.TRUE.equals(template.getActive())) {
            throw new BadRequestException("Template đã ngừng sử dụng");
        }
        return template;
    }

    private List<CvTemplateResponse> toTemplateResponses(List<CvTemplate> templates) {
        return templates.stream()
                .map(t -> CvTemplateResponse.builder()
                        .id(t.getId())
                        .name(t.getName())
                        .description(t.getDescription())
                        .layoutKey(t.getLayoutKey())
                        .active(t.getActive())
                        .sortOrder(t.getSortOrder())
                        .createdAt(t.getCreatedAt())
                        .updatedAt(t.getUpdatedAt())
                        .build())
                .toList();
    }

    private String resolveTitle(String requestedTitle, CvBuilderData data, User candidate) {
        if (requestedTitle != null && !requestedTitle.isBlank()) {
            return requestedTitle.trim();
        }
        if (data.getName() != null && !data.getName().isBlank()) {
            return "CV - " + data.getName().trim();
        }
        if (data.getTitle() != null && !data.getTitle().isBlank()) {
            return "CV - " + data.getTitle().trim();
        }
        return "CV - " + candidate.getFullName();
    }

    private String writeData(CvBuilderData data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new BadRequestException("Dữ liệu CV không hợp lệ");
        }
    }

    private CvBuilderData readData(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, CvBuilderData.class);
        } catch (JsonProcessingException e) {
            log.warn("Bỏ qua dữ liệu CV builder không hợp lệ: {}", e.getMessage());
            return null;
        }
    }

    /** Bản text đơn giản để CV builder vẫn đọc được ở các màn chỉ hiển thị content. */
    private String renderDraftContent(CvBuilderData data) {
        StringBuilder sb = new StringBuilder();
        appendLine(sb, data.getName());
        appendLine(sb, data.getTitle());
        String contact = joinNonBlank(" | ", data.getEmail(), data.getPhone(), data.getLocation(), data.getPortfolio());
        appendLine(sb, contact);
        if (isNotBlank(data.getSummary())) {
            sb.append("\n## Giới thiệu\n").append(data.getSummary().trim()).append('\n');
        }
        if (data.getExperiences() != null && !data.getExperiences().isEmpty()) {
            sb.append("\n## Kinh nghiệm\n");
            for (CvBuilderData.Experience item : data.getExperiences()) {
                if (item == null) continue;
                String head = joinNonBlank(" - ", item.getRole(), item.getCompany());
                if (isNotBlank(head)) sb.append("- ").append(head);
                if (isNotBlank(item.getPeriod())) sb.append(" (").append(item.getPeriod().trim()).append(')');
                if (isNotBlank(head)) sb.append('\n');
                if (isNotBlank(item.getDetails())) sb.append("  ").append(item.getDetails().trim()).append('\n');
            }
        }
        if (data.getEducation() != null && !data.getEducation().isEmpty()) {
            sb.append("\n## Học vấn\n");
            for (CvBuilderData.Education item : data.getEducation()) {
                if (item == null) continue;
                String line = joinNonBlank(" - ", item.getDegree(), item.getSchool());
                if (isNotBlank(line)) {
                    sb.append("- ").append(line);
                    if (isNotBlank(item.getPeriod())) sb.append(" (").append(item.getPeriod().trim()).append(')');
                    sb.append('\n');
                }
            }
        }
        if (isNotBlank(data.getSkills())) {
            sb.append("\n## Kỹ năng\n").append(data.getSkills().trim()).append('\n');
        }
        return sb.toString().trim();
    }

    private void appendLine(StringBuilder sb, String value) {
        if (isNotBlank(value)) {
            sb.append(value.trim()).append('\n');
        }
    }

    private String joinNonBlank(String delimiter, String... values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (isNotBlank(value)) {
                if (!sb.isEmpty()) sb.append(delimiter);
                sb.append(value.trim());
            }
        }
        return sb.toString();
    }

    private boolean isNotBlank(String value) {
        return value != null && !value.isBlank();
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
                .data(readData(cv.getData()))
                .createdAt(cv.getCreatedAt())
                .updatedAt(cv.getUpdatedAt())
                .build();
    }
}
