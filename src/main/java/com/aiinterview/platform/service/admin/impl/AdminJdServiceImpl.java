package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ForbiddenException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.JobTextSanitizer;
import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.dto.request.AdminJdRequest;
import com.aiinterview.platform.model.dto.response.AdminJdResponse;
import com.aiinterview.platform.model.dto.response.JdScreeningReport;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.JobModerationRecord;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.enums.ModerationAction;
import com.aiinterview.platform.model.enums.ModerationActorRole;
import com.aiinterview.platform.model.enums.Role;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.JobModerationRecordRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.security.utils.SecurityUtils;
import com.aiinterview.platform.service.admin.AdminJdService;
import com.aiinterview.platform.service.ai.JdPolicyScreener;
import com.aiinterview.platform.service.job.JdSkillSetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * STAFF đăng JD kèm hai bộ kỹ năng.
 *
 * <p>Vị trí bắt buộc lấy từ catalog đang hoạt động (để gom nhóm tính phần NEED HAVE "chung"), level
 * phải là nhãn {@link LevelRank} đọc được. JD tạo ra đăng ngay — giống luồng cào JD hiện có — và
 * employer là STAFF đang đăng nhập, nên không phát sinh vòng duyệt mới.</p>
 *
 * <p>Bốn lớp bảo vệ khi ghi: mọi trường văn bản do STAFF gửi được làm sạch thẻ HTML trước khi lưu
 * (chống stored XSS), JD vẫn được chấm bằng rule của {@link JdPolicyScreener} và ghi một mốc
 * {@link ModerationAction#PUBLISHED} vào lịch sử kiểm duyệt (để soi lại về sau, không đổi trạng
 * thái), STAFF chỉ sửa được JD do chính mình đăng, và STAFF không tự đặt được trạng thái JD — chỉ
 * ADMIN (D-11).</p>
 *
 * <p>JD của người khác trả 404 chứ không phải 403: 403 xác nhận id đó có thật, biến endpoint thành
 * công cụ dò danh sách JD của toàn hệ thống.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminJdServiceImpl implements AdminJdService {

    /** Ngưỡng điểm sàng lọc coi là đạt; mỗi check không đạt bị trừ 25 điểm. */
    private static final int PASS_SAFETY_SCORE = 60;

    private static final String CREATE_ACTION = "tự đăng JD qua API";

    private static final String UPDATE_ACTION = "cập nhật JD qua API";

    private final JobDescriptionRepository jobDescriptionRepository;
    private final PositionCatalogRepository positionCatalogRepository;
    private final UserRepository userRepository;
    private final JdSkillSetService jdSkillSetService;
    private final JobModerationRecordRepository moderationRecordRepository;

    @Override
    @Transactional
    public AdminJdResponse create(AdminJdRequest request) {
        User actor = SecurityUtils.getCurrentUser(userRepository);
        requireAllowedStatus(actor, request);
        PositionCatalog position = requirePosition(request.getPositionId());
        String level = requireLevel(request.getLevel());

        JobDescription job = JobDescription.builder()
                .employer(actor)
                .title(requireText(JobTextSanitizer.stripTags(request.getTitle()), "Tiêu đề JD"))
                .companyName(requireText(JobTextSanitizer.stripTags(request.getCompanyName()), "Tên công ty"))
                .position(position.getTitle())
                .positionCatalogId(position.getId())
                .experienceLevel(level)
                .location(optionalText(request.getLocation()))
                .salaryRange(optionalText(request.getSalaryRange()))
                .employmentType(optionalText(request.getEmploymentType()))
                .description(JobTextSanitizer.stripTags(request.getDescription()))
                .requirements(JobTextSanitizer.stripTags(request.getRequirements()))
                .status(request.getStatus() == null ? JobStatus.OPEN : request.getStatus())
                .build();
        // Lưu trước để có id: jd_skill_set tham chiếu job_descriptions, và requiredSkills chỉ đồng bộ
        // được sau khi bộ kỹ năng đã qua chuẩn hóa.
        JobDescription saved = jobDescriptionRepository.save(job);
        JdSkillSetService.View skills = jdSkillSetService.save(
                saved.getId(), request.getNeedHave(), request.getGoodToHave());

        saved.setRequiredSkills(joinNeedHaveNames(skills));
        // Chấm điểm sau khi requiredSkills đã đồng bộ, nếu không check "có yêu cầu và kỹ năng" sẽ sai.
        JdScreeningReport report = screenAndRecord(saved, actor, noteFor(actor, CREATE_ACTION));
        saved = jobDescriptionRepository.save(saved);

        log.info("staff jd created: job={} staff={} status={} position={} safetyScore={}",
                saved.getId(), actor.getId(), saved.getStatus(), position.getSlug(), report.getSafetyScore());
        return toResponse(saved, position, level, skills, report);
    }

    @Override
    @Transactional
    public AdminJdResponse update(Long jobId, AdminJdRequest request) {
        User actor = SecurityUtils.getCurrentUser(userRepository);
        JobDescription job = findEditableJob(jobId, actor);
        requireOwner(job, actor);
        requireAllowedStatus(actor, request);
        PositionCatalog position = requirePosition(request.getPositionId());
        String level = requireLevel(request.getLevel());

        job.setTitle(requireText(JobTextSanitizer.stripTags(request.getTitle()), "Tiêu đề JD"));
        job.setCompanyName(requireText(JobTextSanitizer.stripTags(request.getCompanyName()), "Tên công ty"));
        job.setPosition(position.getTitle());
        job.setPositionCatalogId(position.getId());
        job.setExperienceLevel(level);
        job.setLocation(optionalText(request.getLocation()));
        job.setSalaryRange(optionalText(request.getSalaryRange()));
        job.setEmploymentType(optionalText(request.getEmploymentType()));
        job.setDescription(JobTextSanitizer.stripTags(request.getDescription()));
        job.setRequirements(JobTextSanitizer.stripTags(request.getRequirements()));
        if (request.getStatus() != null) {
            job.setStatus(request.getStatus());
        }
        JobDescription saved = jobDescriptionRepository.save(job);
        JdSkillSetService.View skills = jdSkillSetService.save(
                saved.getId(), request.getNeedHave(), request.getGoodToHave());

        saved.setRequiredSkills(joinNeedHaveNames(skills));
        JdScreeningReport report = screenAndRecord(saved, actor, noteFor(actor, UPDATE_ACTION));
        saved = jobDescriptionRepository.save(saved);

        log.info("staff jd updated: job={} staff={} status={} position={} safetyScore={}",
                saved.getId(), actor.getId(), saved.getStatus(), position.getSlug(), report.getSafetyScore());
        return toResponse(saved, position, level, skills, report);
    }

    /**
     * Tìm JD để sửa, đã giới hạn theo chủ sở hữu khi người gọi không phải ADMIN.
     *
     * <p>Người gọi thường (STAFF) tra bằng cặp (id, employer) nên JD của người khác trả về rỗng và
     * đi ra bằng 404 — cùng thông điệp với JD không tồn tại, không lộ id nào có thật. ADMIN tra theo
     * id như cũ vì được phép sửa mọi JD.</p>
     */
    private JobDescription findEditableJob(Long jobId, User actor) {
        if (actor.getRole() == Role.ROLE_ADMIN) {
            return jobDescriptionRepository.findByIdAndDeletedAtIsNull(jobId)
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy JD: " + jobId));
        }
        return jobDescriptionRepository.findByIdAndDeletedAtIsNullAndEmployer_Id(jobId, actor.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy JD: " + jobId));
    }

    /**
     * Lớp phòng thủ thứ hai sau {@link #findEditableJob(Long, User)}: STAFF chỉ sửa JD do chính mình
     * đăng, ADMIN sửa mọi JD — nếu không, bất kỳ tài khoản STAFF nào cũng ghi đè được tin của người
     * khác chỉ bằng cách đoán id.
     */
    private void requireOwner(JobDescription job, User actor) {
        if (actor.getRole() == Role.ROLE_ADMIN) {
            return;
        }
        User employer = job.getEmployer();
        if (employer == null || !Objects.equals(employer.getId(), actor.getId())) {
            throw new ForbiddenException("Bạn chỉ sửa được JD do mình đăng");
        }
    }

    /**
     * STAFF/ADMIN chỉ được để JD ở OPEN khi tự đăng; DRAFT/CLOSED/PENDING_APPROVAL là quyền của
     * ADMIN (D-11). Không chặn thì STAFF tự đưa tin ra khỏi/ vào trạng thái hiển thị mà không qua
     * bất kỳ bước duyệt nào.
     */
    private void requireAllowedStatus(User actor, AdminJdRequest request) {
        JobStatus status = request.getStatus();
        if (actor.getRole() == Role.ROLE_ADMIN || status == null || status == JobStatus.OPEN) {
            return;
        }
        throw new ForbiddenException("Chỉ ADMIN được đặt trạng thái JD");
    }

    /**
     * Ghi chú kiểm duyệt gắn đúng vai trò người thao tác: ADMIN không bị ghi thành STAFF khi sửa tin
     * của người khác.
     */
    private static String noteFor(User actor, String action) {
        return (actor.getRole() == Role.ROLE_ADMIN ? "ADMIN " : "STAFF ") + action;
    }

    /**
     * Chạy rule screener, ghi điểm vào {@code ai_safety_score} và lưu một mốc PUBLISHED vào lịch sử
     * kiểm duyệt. Trạng thái JD không đổi (vẫn OPEN theo quyết định D-11): đây là bản ghi để soi lại,
     * không phải một vòng duyệt mới, nên không dùng APPROVED (sẽ làm sai thống kê duyệt).
     */
    private JdScreeningReport screenAndRecord(JobDescription job, User actor, String note) {
        JdPolicyScreener.Screening screening = JdPolicyScreener.screen(job);
        job.setAiSafetyScore(screening.score());
        moderationRecordRepository.save(JobModerationRecord.builder()
                .job(job)
                .actor(actor)
                .actorRole(actor.getRole() == Role.ROLE_ADMIN
                        ? ModerationActorRole.ADMIN
                        : ModerationActorRole.STAFF)
                .action(ModerationAction.PUBLISHED)
                .note(note)
                .build());
        return toReport(screening);
    }

    /** Đóng gói kết quả sàng lọc thành DTO trả cho STAFF, kèm cờ đạt/không đạt dễ đọc. */
    private JdScreeningReport toReport(JdPolicyScreener.Screening screening) {
        List<JdScreeningReport.Check> checks = screening.checks().stream()
                .map(check -> JdScreeningReport.Check.builder()
                        .key(check.key())
                        .label(check.label())
                        .passed(check.passed())
                        .note(check.note())
                        .build())
                .toList();
        boolean passed = screening.score() >= PASS_SAFETY_SCORE
                || screening.checks().stream().allMatch(JdPolicyScreener.Check::passed);
        return JdScreeningReport.builder()
                .safetyScore(screening.score())
                .passed(passed)
                .checks(checks)
                .build();
    }

    /**
     * {@code requiredSkills} là nguồn đọc của các màn cũ và của nhánh fallback khi JD chưa có bộ kỹ
     * năng, nên phải ghi bằng bộ NEED HAVE <b>đã chuẩn hóa</b> thay vì đúng chuỗi STAFF gõ.
     */
    private String joinNeedHaveNames(JdSkillSetService.View skills) {
        return skills.needHave().stream()
                .map(JdSkillRef::getName)
                .filter(name -> name != null && !name.isBlank())
                .collect(Collectors.joining(", "));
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

    /** Tiêu đề/tên công ty không được rỗng sau khi bỏ thẻ HTML, nếu không JD sẽ lưu chuỗi trắng. */
    private String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(label + " không hợp lệ sau khi loại bỏ HTML");
        }
        return value;
    }

    /**
     * Ba trường tuỳ chọn (địa điểm, lương, hình thức làm việc) cũng bị strip thẻ, nhưng rỗng sau khi
     * strip thì lưu {@code null} thay vì ném 400 như tiêu đề.
     */
    private String optionalText(String value) {
        String cleaned = JobTextSanitizer.stripTags(value);
        return cleaned == null || cleaned.isBlank() ? null : cleaned;
    }

    private AdminJdResponse toResponse(JobDescription job, PositionCatalog position, String level,
                                       JdSkillSetService.View skills, JdScreeningReport report) {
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
                .moderation(report)
                .build();
    }
}
