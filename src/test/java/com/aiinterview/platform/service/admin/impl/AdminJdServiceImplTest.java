package com.aiinterview.platform.service.admin.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.dto.request.AdminJdRequest;
import com.aiinterview.platform.model.dto.response.AdminJdResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * STAFF đăng JD: vị trí phải có trong catalog đang hoạt động, level phải đọc được, JD mặc định OPEN,
 * employer là người đang đăng nhập và hai bộ kỹ năng được ghi cùng transaction.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class AdminJdServiceImplTest {

    private static final String STAFF_EMAIL = "staff@example.com";
    private static final Long POSITION_ID = 3L;
    private static final Long JOB_ID = 42L;

    private AdminJdServiceImpl service;
    private JobDescriptionRepository jobDescriptionRepository;
    private PositionCatalogRepository positionCatalogRepository;
    private UserRepository userRepository;
    private JdSkillSetService jdSkillSetService;
    private User staff;

    @BeforeEach
    void setUp() {
        jobDescriptionRepository = mock(JobDescriptionRepository.class);
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        userRepository = mock(UserRepository.class);
        jdSkillSetService = mock(JdSkillSetService.class);
        service = new AdminJdServiceImpl(jobDescriptionRepository, positionCatalogRepository,
                userRepository, jdSkillSetService);

        staff = User.builder().id(7L).email(STAFF_EMAIL).build();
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
        ArgumentCaptor<JobDescription> captor = ArgumentCaptor.forClass(JobDescription.class);
        verify(jobDescriptionRepository).save(captor.capture());
        JobDescription saved = captor.getValue();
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
    void createKeepsStatusSentByStaff() {
        // Arrange: STAFF muốn giữ JD ở DRAFT để bổ sung sau
        givenActivePosition();
        when(userRepository.findByEmail(STAFF_EMAIL)).thenReturn(Optional.of(staff));
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.create(request(JobStatus.DRAFT));

        // Assert: không bị ép về OPEN
        assertThat(response.getStatus()).isEqualTo(JobStatus.DRAFT);
    }

    @Test
    void createRejectsUnknownLevel() {
        // Arrange: level gõ tay không nằm trong danh sách hợp lệ
        givenActivePosition();
        AdminJdRequest request = request(null);
        request.setLevel("wizard");

        // Act + Assert: chặn trước khi ghi bất cứ thứ gì
        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Level");
        verifyNoInteractions(jobDescriptionRepository, userRepository, jdSkillSetService);
    }

    @Test
    void createRejectsPositionOutsideCatalog() {
        // Arrange: vị trí không tồn tại hoặc đã ngừng hoạt động
        when(positionCatalogRepository.findByIdAndActiveTrue(POSITION_ID)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.create(request(null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(jobDescriptionRepository, jdSkillSetService);
    }

    @Test
    void updateRewritesSkillBandsAndKeepsStatusWhenNotSent() {
        // Arrange: JD đang OPEN, request không gửi status
        JobDescription job = JobDescription.builder().id(JOB_ID).status(JobStatus.OPEN).build();
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.of(job));
        givenActivePosition();
        givenSaveAssignsId();
        givenSkillSetSaved();

        // Act
        AdminJdResponse response = service.update(JOB_ID, request(null));

        // Assert: trạng thái giữ nguyên, vị trí và bộ kỹ năng được ghi đè
        assertThat(response.getStatus()).isEqualTo(JobStatus.OPEN);
        assertThat(job.getPositionCatalogId()).isEqualTo(POSITION_ID);
        verify(jdSkillSetService).save(JOB_ID, List.of("Java"), List.of("Docker"));
    }

    @Test
    void updateRejectsDeletedOrMissingJob() {
        // Arrange: JD không có hoặc đã xoá mềm
        when(jobDescriptionRepository.findByIdAndDeletedAtIsNull(JOB_ID)).thenReturn(Optional.empty());

        // Act + Assert
        assertThatThrownBy(() -> service.update(JOB_ID, request(null)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(jdSkillSetService);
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
}
