package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ForbiddenException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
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
import com.aiinterview.platform.service.job.JdSkillSetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * STAFF đăng JD: vị trí phải có trong catalog đang hoạt động, level phải đọc được, JD mặc định OPEN,
 * employer là người đang đăng nhập và hai bộ kỹ năng được ghi cùng transaction. Bổ sung ba lớp bảo vệ
 * của đợt review: chỉ sửa JD của mình, nội dung bị strip thẻ HTML trước khi lưu, và mỗi lần ghi đều
 * chạy screener + để lại một mốc kiểm duyệt trả về cho STAFF.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class AdminJdServiceImplTest {

    private static final String STAFF_EMAIL = "staff@example.com";
    private static final String OTHER_STAFF_EMAIL = "other-staff@example.com";
    private static final String ADMIN_EMAIL = "admin@example.com";
    private static final Long POSITION_ID = 3L;
    private static final Long JOB_ID = 42L;
    private static final Long OTHER_STAFF_ID = 8L;

    private AdminJdServiceImpl service;
    private JobDescriptionRepository jobDescriptionRepository;
    private PositionCatalogRepository positionCatalogRepository;
    private UserRepository userRepository;
    private JdSkillSetService jdSkillSetService;
    private JobModerationRecordRepository moderationRecordRepository;
    private User staff;

    @BeforeEach
    void setUp() {
        jobDescriptionRepository = mock(JobDescriptionRepository.class);
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        userRepository = mock(UserRepository.class);
        jdSkillSetService = mock(JdSkillSetService.class);
        moderationRecordRepository = mock(JobModerationRecordRepository.class);
        service = new AdminJdServiceImpl(jobDescriptionRepository, positionCatalogRepository,
                userRepository, jdSkillSetService, moderationRecordRepository);

        staff = User.builder().id(7L).email(STAFF_EMAIL).role(Role.ROLE_STAFF).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(STAFF_EMAIL, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createDefaultsToOpenAndUsesCurrentStaffAsEmployer() {
        // Arrange: STAFF chọn vị trí trong catalog, level hợp lệ, JD chưa gửi status
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.create(request(null));

        // Assert: JD đăng ngay, employer là chính STAFF, vị trí chuẩn và NEED HAVE đồng bộ sang requiredSkills
        JobDescription saved = lastSavedJob();
        assertThat(response.getStatus()).isEqualTo(JobStatus.OPEN);
        assertThat(saved.getStatus()).isEqualTo(JobStatus.OPEN);
        assertThat(saved.getEmployer()).isSameAs(staff);
        assertThat(saved.getPositionCatalogId()).isEqualTo(POSITION_ID);
        assertThat(saved.getPosition()).isEqualTo("Backend Developer");
        assertThat(saved.getExperienceLevel()).isEqualTo("SENIOR");
        assertThat(saved.getRequiredSkills()).isEqualTo("Java");
        verify(jdSkillSetService).save(JOB_ID, List.of("Java"), List.of("Docker"));
    }

    @Test
    void createRejectsStatusOtherThanOpenForStaff() {
        // Arrange: STAFF tự đặt DRAFT/CLOSED là quyền của ADMIN (D-11)
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));

        // Act + Assert: chặn trước khi ghi bất cứ thứ gì
        assertThatThrownBy(() -> service.create(request(JobStatus.DRAFT)))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("Chỉ ADMIN được đặt trạng thái JD");
        verifyNoInteractions(jobDescriptionRepository, jdSkillSetService, moderationRecordRepository);
    }

    @Test
    void createLetsAdminChooseStatus() {
        // Arrange: ADMIN đăng tin và được phép giữ DRAFT để bổ sung sau
        User admin = User.builder().id(99L).email(ADMIN_EMAIL).role(Role.ROLE_ADMIN).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ADMIN_EMAIL, null, List.of()));
        when(userRepository.findByEmail(ADMIN_EMAIL)).thenReturn(Optional.of(admin));
        givenActivePosition();
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.create(request(JobStatus.DRAFT));

        // Assert: giữ đúng trạng thái ADMIN gửi và ghi mốc kiểm duyệt mang tên ADMIN
        assertThat(response.getStatus()).isEqualTo(JobStatus.DRAFT);
        assertThat(lastSavedJob().getStatus()).isEqualTo(JobStatus.DRAFT);
        ArgumentCaptor<JobModerationRecord> recordCaptor = ArgumentCaptor.forClass(JobModerationRecord.class);
        verify(moderationRecordRepository).save(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getActorRole()).isEqualTo(ModerationActorRole.ADMIN);
        assertThat(recordCaptor.getValue().getNote()).isEqualTo("ADMIN tự đăng JD qua API");
    }

    @Test
    void createRejectsUnknownLevel() {
        // Arrange: level gõ tay không nằm trong danh sách hợp lệ
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenActivePosition();
        AdminJdRequest request = request(null);
        request.setLevel("wizard");

        // Act + Assert: chặn trước khi ghi bất cứ thứ gì
        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Level");
        verifyNoInteractions(jobDescriptionRepository, jdSkillSetService, moderationRecordRepository);
    }

    @Test
    void createRejectsPositionOutsideCatalog() {
        // Arrange: vị trí không tồn tại hoặc đã ngừng hoạt động
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        when(positionCatalogRepository.findByIdAndActiveTrue(POSITION_ID)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.create(request(null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(jobDescriptionRepository, jdSkillSetService, moderationRecordRepository);
    }

    @Test
    void requiredSkillsComesFromNormalizedViewNotRawRequest() {
        // Arrange: STAFF gõ trùng/khác hoa thường, bộ kỹ năng đã chuẩn hóa trả về 2 NEED HAVE
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        when(jdSkillSetService.save(any(), any(), any())).thenReturn(new JdSkillSetService.View(JOB_ID,
                List.of(JdSkillRef.builder().key("java").name("Java 17").build(),
                        JdSkillRef.builder().key("spring boot").name("Spring Boot").build()),
                List.of(JdSkillRef.builder().key("docker").name("Docker").build()),
                false));
        AdminJdRequest request = request(null);
        request.setNeedHave(List.of("Java 17", "Java", "spring boot"));

        // Act
        service.create(request);

        // Assert: requiredSkills lấy từ view đã chuẩn hóa, không phải chuỗi STAFF gõ
        assertThat(lastSavedJob().getRequiredSkills()).isEqualTo("Java 17, Spring Boot");
    }

    @Test
    void createStripsHtmlBeforeWriting() {
        // Arrange: nội dung chứa script và thẻ định dạng do STAFF dán từ nguồn ngoài
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        givenSkillSetSaved();
        AdminJdRequest request = request(null);
        request.setTitle("<script>alert(1)</script>Senior Backend Developer");
        request.setCompanyName("<b>ACME</b>");
        request.setDescription("<p>Mô tả <b>JD</b></p><script>alert('x')</script>");
        request.setRequirements("<style>p{}</style>Yêu cầu Java");

        // Act
        service.create(request);

        // Assert: không còn thẻ/nội dung script trong dữ liệu sẽ lưu
        JobDescription saved = lastSavedJob();
        assertThat(saved.getTitle()).isEqualTo("Senior Backend Developer");
        assertThat(saved.getCompanyName()).isEqualTo("ACME");
        assertThat(saved.getDescription()).contains("Mô tả").doesNotContain("<script>").doesNotContain("<p>");
        assertThat(saved.getRequirements()).isEqualTo("Yêu cầu Java");
    }

    @Test
    void createRecordsModerationAndReturnsScreeningReport() {
        // Arrange
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.create(request(null));

        // Assert: JD vẫn OPEN (không qua duyệt) nhưng có điểm sàng lọc + 1 mốc APPROVED của STAFF
        JobDescription saved = lastSavedJob();
        assertThat(saved.getStatus()).isEqualTo(JobStatus.OPEN);
        assertThat(saved.getAiSafetyScore()).isNotNull();

        ArgumentCaptor<JobModerationRecord> recordCaptor = ArgumentCaptor.forClass(JobModerationRecord.class);
        verify(moderationRecordRepository).save(recordCaptor.capture());
        JobModerationRecord record = recordCaptor.getValue();
        assertThat(record.getJob()).isSameAs(saved);
        assertThat(record.getActor()).isSameAs(staff);
        assertThat(record.getActorRole()).isEqualTo(ModerationActorRole.STAFF);
        assertThat(record.getAction()).isEqualTo(ModerationAction.PUBLISHED);
        assertThat(record.getNote()).isEqualTo("STAFF tự đăng JD qua API");

        // Assert: response kèm báo cáo để STAFF biết hệ thống đã kiểm gì
        JdScreeningReport report = response.getModeration();
        assertThat(report).isNotNull();
        assertThat(report.getSafetyScore()).isEqualTo(saved.getAiSafetyScore());
        assertThat(report.getChecks()).extracting(JdScreeningReport.Check::getKey)
                .containsExactly("IT_RELEVANT_TITLE", "DESCRIPTION_LONG_ENOUGH",
                        "REQUIREMENTS_PRESENT", "NO_CONTACT_LEAKS");
        assertThat(report.isPassed()).isFalse();
    }

    @Test
    void createStripsHtmlFromOptionalFields() {
        // Arrange: địa điểm/lương/hình thức cũng là text tự do và từng không được lọc
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        givenSkillSetSaved();
        AdminJdRequest request = request(null);
        request.setLocation("<b>Hà Nội</b>");
        request.setSalaryRange("<script>alert(1)</script>20-30 triệu");
        request.setEmploymentType("   ");

        // Act
        service.create(request);

        // Assert: strip thẻ; chuỗi rỗng sau strip lưu null thay vì ném 400
        JobDescription saved = lastSavedJob();
        assertThat(saved.getLocation()).isEqualTo("Hà Nội");
        assertThat(saved.getSalaryRange()).isEqualTo("20-30 triệu");
        assertThat(saved.getEmploymentType()).isNull();
    }

    @Test
    void updateRejectsStatusChangeByStaff() {
        // Arrange: STAFF sửa JD của mình nhưng cố đổi trạng thái sang CLOSED
        givenExistingJob(ownedJob(staff));
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));

        // Act + Assert: trạng thái hiển thị là quyền của ADMIN
        assertThatThrownBy(() -> service.update(JOB_ID, request(JobStatus.CLOSED)))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("Chỉ ADMIN được đặt trạng thái JD");
        verify(jdSkillSetService, never()).save(any(), any(), any());
    }

    @Test
    void updateRewritesSkillBandsAndKeepsStatusWhenNotSent() {
        // Arrange: JD đang OPEN do chính STAFF đăng, request không gửi status
        JobDescription job = ownedJob(staff);
        givenExistingJob(job);
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenActivePosition();
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.update(JOB_ID, request(null));

        // Assert: trạng thái giữ nguyên, vị trí và bộ kỹ năng được ghi đè
        assertThat(response.getStatus()).isEqualTo(JobStatus.OPEN);
        assertThat(job.getPositionCatalogId()).isEqualTo(POSITION_ID);
        assertThat(job.getRequiredSkills()).isEqualTo("Java");
        verify(jdSkillSetService).save(JOB_ID, List.of("Java"), List.of("Docker"));
        verify(moderationRecordRepository).save(any(JobModerationRecord.class));
    }

    @Test
    void updateRejectsJdOwnedByAnotherStaff() {
        // Arrange: JD của STAFF khác — truy vấn theo cặp (id, employer) không thấy nên 404
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNullAndEmployer_Id(JOB_ID, 7L))
                .thenReturn(Optional.empty());
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));

        // Act + Assert: 404 thay vì 403 để không xác nhận id đó có thật
        assertThatThrownBy(() -> service.update(JOB_ID, request(null)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy JD: " + JOB_ID);
        verify(jdSkillSetService, never()).save(any(), any(), any());
        verify(jobDescriptionRepository, never()).save(any(JobDescription.class));
    }

    @Test
    void updateAllowsAdminToEditAnyJd() {
        // Arrange: ADMIN sửa JD do STAFF khác đăng
        User admin = User.builder().id(99L).email(ADMIN_EMAIL).role(Role.ROLE_ADMIN).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(ADMIN_EMAIL, null, List.of()));
        JobDescription job = ownedJob(staff);
        givenExistingJob(job);
        when(userRepository.findByEmail(ADMIN_EMAIL)).thenReturn(Optional.of(admin));
        givenActivePosition();
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.update(JOB_ID, request(null));

        // Assert: ADMIN không bị chặn và mốc kiểm duyệt ghi nhận đúng vai trò
        assertThat(response.getJobId()).isEqualTo(JOB_ID);
        ArgumentCaptor<JobModerationRecord> recordCaptor = ArgumentCaptor.forClass(JobModerationRecord.class);
        verify(moderationRecordRepository).save(recordCaptor.capture());
        assertThat(recordCaptor.getValue().getActorRole()).isEqualTo(ModerationActorRole.ADMIN);
        assertThat(recordCaptor.getValue().getNote()).isEqualTo("ADMIN cập nhật JD qua API");
    }

    @Test
    void updateRejectsDeletedOrMissingJob() {
        // Arrange: JD không có hoặc đã xoá mềm (STAFF tra theo cặp id + employer)
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNullAndEmployer_Id(JOB_ID, 7L))
                .thenReturn(Optional.empty());

        // Act + Assert: 404 giữ ưu tiên trước mọi kiểm tra quyền
        assertThatThrownBy(() -> service.update(JOB_ID, request(null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(jdSkillSetService, moderationRecordRepository);
    }

    /** JD đang tồn tại trong DB, chủ sở hữu là người đăng nhập. */
    private JobDescription ownedJob(User employer) {
        return JobDescription.builder().id(JOB_ID).employer(employer).status(JobStatus.OPEN).build();
    }

    private AdminJdRequest request(JobStatus status) {
        return AdminJdRequest.builder()
                .title("Senior Backend Developer")
                .companyName("ACME")
                .positionId(POSITION_ID)
                .level("senior")
                .needHave(List.of("Java"))
                .goodToHave(List.of("Docker"))
                .status(status)
                .build();
    }

    private void givenActivePosition() {
        when(positionCatalogRepository.findByIdAndActiveTrue(POSITION_ID)).thenReturn(Optional.of(
                PositionCatalog.builder()
                        .id(POSITION_ID)
                        .title("Backend Developer")
                        .slug("backend-developer")
                        .level("MID")
                        .active(true)
                        .build()));
    }

    private void givenExistingJob(JobDescription job) {
        // ADMIN tra theo id, STAFF tra theo cặp (id, employer): mock cả hai để test ngắn gọn
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.of(job));
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNullAndEmployer_Id(JOB_ID, 7L))
                .thenReturn(Optional.of(job));
    }

    private void givenSaveAssignsId() {
        when(jobDescriptionRepository.save(any(JobDescription.class))).thenAnswer(invocation -> {
            JobDescription job = invocation.getArgument(0);
            job.setId(JOB_ID);
            return job;
        });
    }

    private void givenSkillSetSaved() {
        when(jdSkillSetService.save(JOB_ID, List.of("Java"), List.of("Docker"))).thenReturn(
                new JdSkillSetService.View(JOB_ID,
                        List.of(JdSkillRef.builder().key("java").name("Java").build()),
                        List.of(JdSkillRef.builder().key("docker").name("Docker").build()),
                        false));
    }

    /** create/update lưu job hai lần (lấy id rồi đồng bộ requiredSkills) — kiểm bản ghi cuối cùng. */
    private JobDescription lastSavedJob() {
        ArgumentCaptor<JobDescription> captor = ArgumentCaptor.forClass(JobDescription.class);
        verify(jobDescriptionRepository, times(2)).save(captor.capture());
        List<JobDescription> values = captor.getAllValues();
        return values.get(values.size() - 1);
    }
}
