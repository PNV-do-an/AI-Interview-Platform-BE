package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.util.JdSkillCodec;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.entity.JdSkillSet;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.repository.JdSkillSetRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.service.job.JdSkillSetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Hai bộ kỹ năng của JD: chuẩn hóa khóa, một kỹ năng chỉ thuộc một bộ, NEED HAVE không được rỗng,
 * và dữ liệu JD cũ (chỉ có {@code requiredSkills}) phải đọc được để không chặn gợi ý.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class JdSkillSetServiceImplTest {

    private static final Long JOB_ID = 9L;

    private JdSkillSetServiceImpl service;
    private JdSkillSetRepository jdSkillSetRepository;
    private JobDescriptionRepository jobDescriptionRepository;

    @BeforeEach
    void setUp() {
        jdSkillSetRepository = mock(JdSkillSetRepository.class);
        jobDescriptionRepository = mock(JobDescriptionRepository.class);
        service = new JdSkillSetServiceImpl(jdSkillSetRepository, jobDescriptionRepository);
    }

    @Test
    void saveNormalizesKeysAndKeepsFirstDisplayName() {
        // Arrange: STAFF gõ cùng một kỹ năng bằng nhiều cách và kèm phiên bản
        givenNoStoredSet();
        givenSaveReturnsArgument();

        // Act
        JdSkillSetService.View view = service.save(JOB_ID,
                List.of("Java 17", "Java", "REST API", "RESTful APIs"), List.of());

        // Assert: gộp còn 2 khóa, tên hiển thị là lần xuất hiện đầu tiên
        assertThat(view.needHave())
                .extracting(JdSkillRef::getKey, JdSkillRef::getName)
                .containsExactly(tuple("java", "Java 17"), tuple("rest api", "REST API"));
        assertThat(view.goodToHave()).isEmpty();
        assertThat(view.fallback()).isFalse();
    }

    @Test
    void saveKeepsSkillThatAppearsInBothSetsOnlyInGoodToHave() {
        // Arrange: "Java" vừa là bắt buộc vừa là ưu tiên — dữ liệu nhập trùng của STAFF
        givenNoStoredSet();
        givenSaveReturnsArgument();

        // Act
        JdSkillSetService.View view = service.save(JOB_ID,
                List.of("Java", "Spring Boot"), List.of("Java"));

        // Assert: NEED HAVE chỉ còn Spring Boot, Java nằm ở GOOD TO HAVE
        assertThat(view.needHave()).extracting(JdSkillRef::getKey).containsExactly("spring boot");
        assertThat(view.goodToHave()).extracting(JdSkillRef::getKey).containsExactly("java");
    }

    @Test
    void saveRejectsJdWithoutNeedHave() {
        // Arrange: chỉ gửi kỹ năng "có thể có" hoặc chuỗi rỗng
        // Act + Assert: JD không có NEED HAVE là dữ liệu vô nghĩa để chấm điểm
        assertThatThrownBy(() -> service.save(JOB_ID, List.of(" ", ""), List.of("Docker")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("NEED HAVE");
        verifyNoInteractions(jdSkillSetRepository);
    }

    @Test
    void resolveFallsBackToLegacyRequiredSkills() {
        // Arrange: JD import cũ chỉ có requiredSkills, chưa được STAFF nhập bộ kỹ năng
        when(jdSkillSetRepository.findByJobId(JOB_ID)).thenReturn(Optional.empty());
        when(jobDescriptionRepository.findById(JOB_ID)).thenReturn(Optional.of(
                JobDescription.builder()
                        .id(JOB_ID)
                        .requiredSkills("Java; Spring Boot | SQL")
                        .build()));

        // Act
        JdSkillSetService.View view = service.resolve(JOB_ID);

        // Assert: tách được cả 3 dấu phân cách, GOOD TO HAVE rỗng, đánh dấu là dữ liệu suy ra
        assertThat(view.needHave()).extracting(JdSkillRef::getKey)
                .containsExactly("java", "spring boot", "sql");
        assertThat(view.goodToHave()).isEmpty();
        assertThat(view.fallback()).isTrue();
    }

    @Test
    void resolveAllMergesStoredSetAndLegacyRowInOneCall() {
        // Arrange: JD 1 đã có bộ kỹ năng, JD 2 chỉ có requiredSkills
        JdSkillSet stored = JdSkillSet.builder()
                .id(1L)
                .jobId(1L)
                .needHave(JdSkillCodec.encode(List.of(JdSkillRef.builder().key("java").name("Java").build())))
                .goodToHave(JdSkillCodec.encode(List.of(JdSkillRef.builder().key("docker").name("Docker").build())))
                .build();
        when(jdSkillSetRepository.findByJobIdIn(List.of(1L, 2L))).thenReturn(List.of(stored));
        when(jobDescriptionRepository.findAllById(List.of(2L))).thenReturn(List.of(
                JobDescription.builder().id(2L).requiredSkills("Python, Django").build()));

        // Act
        Map<Long, JdSkillSetService.View> views = service.resolveAll(List.of(1L, 2L));

        // Assert: mỗi JD một kết quả, cờ fallback phân biệt nguồn dữ liệu
        assertThat(views).hasSize(2);
        assertThat(views.get(1L).fallback()).isFalse();
        assertThat(views.get(1L).goodToHave()).extracting(JdSkillRef::getKey).containsExactly("docker");
        assertThat(views.get(2L).fallback()).isTrue();
        assertThat(views.get(2L).needHave()).extracting(JdSkillRef::getKey)
                .containsExactly("python", "django");
    }

    @Test
    void resolveAllReturnsEmptyWithoutTouchingRepositories() {
        // Arrange + Act: không có JD nào cần chấm
        // Assert: không phát sinh query
        assertThatCode(() -> {
            assertThat(service.resolveAll(List.of())).isEmpty();
        }).doesNotThrowAnyException();
        verifyNoInteractions(jdSkillSetRepository, jobDescriptionRepository);
    }

    private void givenNoStoredSet() {
        when(jdSkillSetRepository.findByJobId(JOB_ID)).thenReturn(Optional.empty());
    }

    private void givenSaveReturnsArgument() {
        when(jdSkillSetRepository.save(any(JdSkillSet.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }
}
