package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.model.dto.request.AdminJdRequest;
import com.aiinterview.platform.model.dto.response.AdminJdResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.admin.AdminJdService;
import com.aiinterview.platform.service.job.JdSkillSetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * STAFF đăng JD kèm hai bộ kỹ năng.
 *
 * <p>Vị trí bắt buộc lấy từ catalog đang hoạt động (để gom nhóm tính phần NEED HAVE "chung"), level
 * phải là nhãn {@link LevelRank} đọc được. JD tạo ra đăng ngay — giống luồng cào JD hiện có — và
 * employer là STAFF đang đăng nhập, nên không phát sinh vòng duyệt mới.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminJdServiceImpl implements AdminJdService {

    private final JobDescriptionRepository jobDescriptionRepository;
    private final PositionCatalogRepository positionCatalogRepository;
    private final UserRepository userRepository;
    private final JdSkillSetService jdSkillSetService;

    @Override
    @Transactional
    public AdminJdResponse create(AdminJdRequest request) {
        PositionCatalog position = requirePosition(request.getPositionId());
        String level = requireLevel(request.getLevel());
        User actor = SecurityUtils.getCurrentUser(userRepository);

        JobDescription job = JobDescription.builder()
                .employer(actor)
                .title(request.getTitle().trim())
                .companyName(request.getCompanyName().trim())
                .position(position.getTitle())
                .positionCatalogId(position.getId())
                .experienceLevel(level)
                .location(request.getLocation())
                .salaryRange(request.getSalaryRange())
                .employmentType(request.getEmploymentType())
                .description(request.getDescription())
                .requirements(request.getRequirements())
                // Giữ requiredSkills đồng bộ để các màn đọc dữ liệu cũ vẫn thấy kỹ năng bắt buộc.
                .requiredSkills(String.join(", ", request.getNeedHave()))
                .status(request.getStatus() == null ? JobStatus.OPEN : request.getStatus())
                .build();
        JobDescription saved = jobDescriptionRepository.save(job);
        JdSkillSetService.View skills = jdSkillSetService.save(
                saved.getId(), request.getNeedHave(), request.getGoodToHave());

        log.info("staff jd created: job={} staff={} status={} position={}",
                saved.getId(), actor.getEmail(), saved.getStatus(), position.getSlug());
        return toResponse(saved, position, level, skills);
    }

    @Override
    @Transactional
    public AdminJdResponse update(Long jobId, AdminJdRequest request) {
        JobDescription job = jobDescriptionRepository.findByIdAndDeletedAtIsNull(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy JD: " + jobId));
        PositionCatalog position = requirePosition(request.getPositionId());
        String level = requireLevel(request.getLevel());

        job.setTitle(request.getTitle().trim());
        job.setCompanyName(request.getCompanyName().trim());
        job.setPosition(position.getTitle());
        job.setPositionCatalogId(position.getId());
        job.setExperienceLevel(level);
        job.setLocation(request.getLocation());
        job.setSalaryRange(request.getSalaryRange());
        job.setEmploymentType(request.getEmploymentType());
        job.setDescription(request.getDescription());
        job.setRequirements(request.getRequirements());
        job.setRequiredSkills(String.join(", ", request.getNeedHave()));
        if (request.getStatus() != null) {
            job.setStatus(request.getStatus());
        }
        JobDescription saved = jobDescriptionRepository.save(job);
        JdSkillSetService.View skills = jdSkillSetService.save(
                saved.getId(), request.getNeedHave(), request.getGoodToHave());

        log.info("staff jd updated: job={} status={} position={}",
                saved.getId(), saved.getStatus(), position.getSlug());
        return toResponse(saved, position, level, skills);
    }

    private PositionCatalog requirePosition(Long positionId) {
        return positionCatalogRepository.findByIdAndActiveTrue(positionId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy vị trí đang hoạt động: " + positionId));
    }

    private String requireLevel(String rawLevel) {
        String level = rawLevel == null ? "" : rawLevel.trim();
        if (LevelRank.rank(level) == null) {
            throw new BadRequestException("Level không hợp lệ: " + rawLevel);
        }
        return level.toUpperCase(Locale.ROOT);
    }

    private AdminJdResponse toResponse(JobDescription job, PositionCatalog position, String level,
                                       JdSkillSetService.View skills) {
        return AdminJdResponse.builder()
                .jobId(job.getId())
                .title(job.getTitle())
                .companyName(job.getCompanyName())
                .positionId(position.getId())
                .positionName(position.getTitle())
                .level(level)
                .status(job.getStatus())
                .needHave(skills.needHave())
                .goodToHave(skills.goodToHave())
                .build();
    }
}
