package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.dto.response.JdRecommendationResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.job.JdSkillSetService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Gợi ý JD theo NEED HAVE / GOOD TO HAVE: phần CHUNG tính bằng phép giao 100% trên nhóm vị trí +
 * level, điểm theo trọng số 3/1, định danh {@code NOTHING} cho JD không có yêu cầu đặc biệt, và thứ
 * tự xếp hạng phải tất định giữa hai lần gọi trên cùng dữ liệu.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class JdMatchServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long CV_ID = 11L;
    private static final Long POSITION_ID = 100L;

    private JdMatchServiceImpl service;
    private JobDescriptionRepository jobDescriptionRepository;
    private PositionCatalogRepository positionCatalogRepository;
    private JdSkillSetService jdSkillSetService;
    private UserCvRepository userCvRepository;
    private UserSkillRepository userSkillRepository;

    @BeforeEach
    void setUp() {
        jobDescriptionRepository = mock(JobDescriptionRepository.class);
        positionCatalogRepository = mock(PositionCatalogRepository.class);
        jdSkillSetService = mock(JdSkillSetService.class);
        userCvRepository = mock(UserCvRepository.class);
        userSkillRepository = mock(UserSkillRepository.class);
        service = new JdMatchServiceImpl(jobDescriptionRepository, positionCatalogRepository,
                jdSkillSetService, userCvRepository, userSkillRepository);
    }

    @Test
    void keepsOnlySkillsPresentInEveryJdOfTheGroupAsCommon() {
        // Arrange: 2 JD cùng vị trí + level, mỗi JD 10 NEED HAVE nhưng chỉ chung duy nhất "Java"
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription first = catalogJob(1L, "Backend Java Engineer", POSITION_ID, "MID");
        JobDescription second = catalogJob(2L, "Backend Java Engineer (Platform)", POSITION_ID, "MID");
        givenOpenJobs(first, second);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Spring Boot", "SQL", "Docker", "Kafka",
                        "Redis", "AWS", "Git", "Maven", "JUnit"), List.of()),
                2L, skills(2L, List.of("Java", "Python", "Go", "Rust", "Node.js",
                        "React", "Vue", "Angular", "Svelte", "Elm"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: CHUNG đúng bằng giao 100% — chỉ "Java"; 9/10 yêu cầu của mỗi JD vẫn là RIÊNG
        assertThat(result).hasSize(2);
        assertThat(result).allSatisfy(row -> {
            assertThat(row.getCommonNeedHave()).containsExactly("Java");
            assertThat(row.getRequirementCount()).isEqualTo(10);
            assertThat(row.getMatchedNeedHave().size() + row.getMissingNeedHave().size()).isEqualTo(10);
        });
        assertThat(result).allSatisfy(row -> assertThat(row.getPositionKey()).isEqualTo("backend java engineer"));
    }

    @Test
    void fallsBackToPositionGroupWhenLevelSplitsTheGroup() {
        // Arrange: cùng vị trí nhưng một JD MID, một JD SENIOR nên nhóm "vị trí + level" chỉ có 1 JD
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription middle = catalogJob(1L, "Mid Backend", POSITION_ID, "MID");
        JobDescription senior = catalogJob(2L, "Senior Backend", POSITION_ID, "SENIOR");
        givenOpenJobs(middle, senior);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "SQL"), List.of()),
                2L, skills(2L, List.of("Java", "SQL", "Kafka"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: hạ xuống nhóm theo vị trí nên vẫn có CHUNG là "Java" và "SQL" cho cả hai Jd
        assertThat(rowOf(result, 1L).getCommonNeedHave()).containsExactly("Java", "SQL");
        assertThat(rowOf(result, 2L).getCommonNeedHave()).containsExactly("Java", "SQL");
    }

    @Test
    void treatsEveryRequirementAsSpecificWhenGroupHasOnlyOneJd() {
        // Arrange: nhóm chỉ có 1 JD nên không thể có phần CHUNG
        givenOpenJobs(job(1L, "Backend Java Engineer", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(1L, skills(1L, List.of("Java", "Docker", "SQL"), List.of())));
        givenCv("MIDDLE", "Python");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: toàn bộ NEED HAVE là RIÊNG, không khớp kỹ năng nào nên điểm 0
        JdRecommendationResponse row = result.get(0);
        assertThat(row.getCommonNeedHave()).isEmpty();
        assertThat(row.getMissingNeedHave()).containsExactly("Java", "Docker", "SQL");
        assertThat(row.getMatchedNeedHave()).isEmpty();
        assertThat(row.isMeetsAllNeedHave()).isFalse();
        assertThat(row.getScore()).isEqualTo(0.0);
    }

    @Test
    void appliesNeedHaveAndGoodToHaveWeights() {
        // Arrange: NEED HAVE 1 khớp/1 thiếu, GOOD TO HAVE 1 khớp (AC-15)
        givenOpenJobs(job(1L, "Backend Java Engineer", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(1L, skills(1L, List.of("Java", "Docker"), List.of("Kubernetes"))));
        givenCv("MIDDLE", "Java", "Kubernetes");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: 100 × (3×1 + 1×1) / (3×2 + 1×1) = 57,14… làm tròn 1 chữ số thập phân
        JdRecommendationResponse row = result.get(0);
        assertThat(row.getScore()).isCloseTo(57.1, offset(0.01));
        assertThat(row.getMatchedNeedHave()).containsExactly("Java");
        assertThat(row.getMissingNeedHave()).containsExactly("Docker");
        assertThat(row.getMatchedGoodToHave()).containsExactly("Kubernetes");
        assertThat(row.isMeetsAllNeedHave()).isFalse();
    }

    @Test
    void scoresNothingAndRanksLastWhenJdHasNoNeedHave() {
        // Arrange: 1 JD cũ chưa có NEED HAVE và 1 JD đầy đủ khớp 100%
        JobDescription legacy = job(1L, "Legacy JD", "Backend Java Engineer", "MID");
        JobDescription complete = job(2L, "Fresh JD", "Backend Java Engineer", "MID");
        givenOpenJobs(legacy, complete);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of(), List.of()),
                2L, skills(2L, List.of("Java"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: JD thiếu dữ liệu xếp cuối, điểm null, không 500 và không bị coi là đủ yêu cầu sai
        assertThat(result).extracting(JdRecommendationResponse::getJobId).containsExactly(2L, 1L);
        assertThat(result.get(0).getScore()).isEqualTo(100.0);
        JdRecommendationResponse legacyRow = result.get(1);
        assertThat(legacyRow.getScore()).isNull();
        assertThat(legacyRow.getRequirementCount()).isZero();
        assertThat(legacyRow.isMeetsAllNeedHave()).isTrue();
        assertThat(legacyRow.getCommonNeedHave()).isEmpty();
        assertThat(legacyRow.getGoodToHaveKey()).isEqualTo("NOTHING");
    }

    @Test
    void identifiesGoodToHaveSetAsNothingWhenEmpty() {
        // Arrange: một JD không có GOOD TO HAVE, một JD có 2 kỹ năng "có thể có"
        JobDescription nothing = job(1L, "No Extras", "Backend Java Engineer", "MID");
        JobDescription extras = job(2L, "With Extras", "Backend Java Engineer", "MID");
        givenOpenJobs(nothing, extras);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java"), List.of()),
                2L, skills(2L, List.of("Java"), List.of("Kubernetes", "Docker"))));
        givenCv("MIDDLE", "Java", "Kubernetes", "Docker");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: rỗng ⇒ "NOTHING"; có dữ liệu ⇒ khóa đã sắp xếp nối bằng dấu |
        assertThat(rowOf(result, 1L).getGoodToHaveKey()).isEqualTo("NOTHING");
        assertThat(rowOf(result, 2L).getGoodToHaveKey()).isEqualTo("docker|kubernetes");
        assertThat(rowOf(result, 2L).getMatchedGoodToHave()).containsExactly("Kubernetes", "Docker");
    }

    @Test
    void groupsByGoodToHaveKeyAndPositionWhenGroupFlagIsOn() {
        // Arrange: 3 JD cùng vị trí + NEED HAVE; 2 JD trùng GOOD TO HAVE "Kubernetes", 1 JD "Redis"
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription first = catalogJob(1L, "A Backend", POSITION_ID, "MID");
        JobDescription second = catalogJob(2L, "B Backend", POSITION_ID, "MID");
        JobDescription third = catalogJob(3L, "C Backend", POSITION_ID, "MID");
        givenOpenJobs(first, second, third);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Docker"), List.of("Kubernetes")),
                2L, skills(2L, List.of("Java", "Docker"), List.of("Kubernetes")),
                3L, skills(3L, List.of("Java", "Docker"), List.of("Redis"))));
        givenCv("MID", "Java", "Docker");

        // Act
        List<JdRecommendationResponse> all = service.recommend(USER_ID, 10, false);
        List<JdRecommendationResponse> grouped = service.recommend(USER_ID, 10, true);

        // Assert: không nhóm trả 3 dòng; nhóm giữ JD đứng đầu của mỗi khoá goodToHaveKey@positionKey
        assertThat(all).hasSize(3);
        assertThat(grouped).hasSize(2);
        assertThat(grouped).extracting(JdRecommendationResponse::getGoodToHaveKey)
                .containsExactly("kubernetes", "redis");
        assertThat(grouped).extracting(JdRecommendationResponse::getJobId).containsExactly(1L, 3L);
    }

    @Test
    void keepsNothingJdsOfDifferentPositionsWhenGrouping() {
        // Arrange: 2 JD đều không có GOOD TO HAVE nhưng ở 2 vị trí khác nhau
        givenOpenJobs(
                job(1L, "Backend Java", "Backend Java Engineer", "MID"),
                job(2L, "Data Engineer", "Data Engineer", "MID"));
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java"), List.of()),
                2L, skills(2L, List.of("SQL"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> grouped = service.recommend(USER_ID, 10, true);

        // Assert: khoá nhóm có positionKey nên 2 JD NOTHING khác vị trí vẫn là 2 dòng
        assertThat(grouped).hasSize(2);
        assertThat(grouped).extracting(JdRecommendationResponse::getGoodToHaveKey)
                .containsOnly("NOTHING");
    }

    @Test
    void appliesLimitAfterGrouping() {
        // Arrange: nhóm "kubernetes" có 2 JD điểm cao hơn, nhóm "redis" chỉ 1 JD điểm thấp hơn
        givenOpenJobs(
                job(1L, "A Backend", "Backend Java Engineer", "MID"),
                job(2L, "B Backend", "Backend Java Engineer", "MID"),
                job(3L, "C Backend", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java"), List.of("Kubernetes")),
                2L, skills(2L, List.of("Java"), List.of("Kubernetes")),
                3L, skills(3L, List.of("Java", "Docker"), List.of("Redis"))));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> grouped = service.recommend(USER_ID, 2, true);

        // Assert: cắt sau khi nhóm nên vẫn đủ 2 dòng của 2 nhóm khác nhau
        assertThat(grouped).extracting(JdRecommendationResponse::getJobId).containsExactly(1L, 3L);
        assertThat(grouped).extracting(JdRecommendationResponse::getGoodToHaveKey)
                .containsExactly("kubernetes", "redis");
    }

    @Test
    void ranksMoreRequirementsFirstWhenScoresAreEqual() {
        // Arrange: JD 8 yêu cầu khớp 4 và JD 2 yêu cầu khớp 1 — cùng 50%
        JobDescription broad = job(1L, "A Broad Backend", "Backend Java Engineer", "MID");
        JobDescription narrow = job(2L, "B Narrow Backend", "Backend Java Engineer", "MID");
        givenOpenJobs(broad, narrow);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Docker", "Kafka", "Redis",
                        "AWS", "Go", "Rust", "PHP"), List.of()),
                2L, skills(2L, List.of("Java", "Python"), List.of())));
        givenCv("MIDDLE", "Java", "Docker", "Kafka", "Redis");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: bằng điểm thì JD nhiều yêu cầu hơn đứng trước
        assertThat(result).extracting(JdRecommendationResponse::getJobId).containsExactly(1L, 2L);
        assertThat(result).extracting(JdRecommendationResponse::getScore).containsExactly(50.0, 50.0);
    }

    @Test
    void breaksFullTiesByTitleThenJobId() {
        // Arrange: 3 JD cùng điểm, cùng số yêu cầu; 2 JD trùng tiêu đề (khác id), 1 JD tiêu đề khác
        givenOpenJobs(
                job(9L, "Backend Developer", "Backend Java Engineer", "MID"),
                job(3L, "Backend Developer", "Backend Java Engineer", "MID"),
                job(5L, "alpha backend", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(
                9L, skills(9L, List.of("Java"), List.of()),
                3L, skills(3L, List.of("Java"), List.of()),
                5L, skills(5L, List.of("Java"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: tiêu đề tăng dần (không phân biệt hoa thường) rồi tới id — tất định giữa 2 lần gọi
        assertThat(result).extracting(JdRecommendationResponse::getJobId).containsExactly(5L, 3L, 9L);
        assertThat(service.recommend(USER_ID, 10, false)).extracting(JdRecommendationResponse::getJobId)
                .containsExactly(5L, 3L, 9L);
    }

    @Test
    void rejectsRecommendationWhenCvHasNoSkill() {
        // Arrange: user chưa upload CV, và trường hợp CV đã scan nhưng không bóc được kỹ năng
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());

        // Act + Assert: trả 400 để FE nhắc scan CV thay vì danh sách rỗng gây hiểu nhầm
        assertThatThrownBy(() -> service.recommend(USER_ID, 10, false))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Hãy Scan CV trước");

        // Assert: CV rỗng thì không đọc JD nào — thoát sớm trước khi chấm điểm
        verifyNoInteractions(jobDescriptionRepository);
    }

    @Test
    void rejectsRecommendationWhenScannedCvHasNoSkill() {
        // Arrange: có CV nhưng bảng user_skill rỗng
        UserCv cv = UserCv.builder().id(CV_ID).targetLevel("MIDDLE").build();
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        when(userSkillRepository.findByCvId(CV_ID)).thenReturn(List.of());

        // Act + Assert: cùng một message với trường hợp chưa có CV
        assertThatThrownBy(() -> service.recommend(USER_ID, 10, false))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Hãy Scan CV trước");
    }

    @Test
    void rejectsDetailOfJdThatIsNotOpen() {
        // Arrange: JD 42 đang DRAFT (hoặc đã xoá mềm) nên không nằm trong danh sách JD OPEN; user còn chưa có CV
        givenOpenJobs(job(1L, "Open JD", "Backend Java Engineer", "MID"));

        // Act + Assert: 404 cùng một message cho mọi trường hợp không công khai, kiểm tra JD trước CV
        assertThatThrownBy(() -> service.match(USER_ID, 42L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Không tìm thấy JD: 42");
        verifyNoInteractions(userCvRepository);
    }

    @Test
    void returnsDetailWithSameCommonAugmentationAsList() {
        // Arrange: 2 JD cùng vị trí + level, NEED HAVE chung duy nhất "Java"
        givenOpenJobs(
                job(1L, "Backend Java Engineer", "Backend Java Engineer", "MID"),
                job(2L, "Backend Java Engineer (Data)", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Spring Boot"), List.of("Docker")),
                2L, skills(2L, List.of("Java", "SQL"), List.of())));
        givenCv("MIDDLE", "Java", "Docker");

        // Act
        JdRecommendationResponse detail = service.match(USER_ID, 1L);

        // Assert: chi tiết dùng đúng ngữ cảnh nhóm như danh sách nên commonNeedHave không lệch
        assertThat(detail.getJobId()).isEqualTo(1L);
        assertThat(detail.getCommonNeedHave()).containsExactly("Java");
        assertThat(detail.getMatchedNeedHave()).containsExactly("Java");
        assertThat(detail.getMissingNeedHave()).containsExactly("Spring Boot");
        assertThat(detail.getMatchedGoodToHave()).containsExactly("Docker");
        assertThat(detail.getGoodToHaveKey()).isEqualTo("docker");
        assertThat(detail.getLevelGap()).isZero();
        assertThat(detail.getScore()).isCloseTo(57.1, offset(0.01));
    }

    /** Stub danh sách JD đang mở mà service sẽ chấm điểm. */
    private void givenOpenJobs(JobDescription... jobs) {
        when(jobDescriptionRepository.findByStatusAndDeletedAtIsNullOrderByIdAsc(JobStatus.OPEN))
                .thenReturn(List.of(jobs));
    }

    /** Stub bộ kỹ năng của từng JD (đã chuẩn hóa khóa như {@code jd_skill_set} lưu trong DB). */
    private void givenSkillSets(Map<Long, JdSkillSetService.View> views) {
        when(jdSkillSetService.resolveAll(any())).thenReturn(views);
    }

    /** Stub danh mục vị trí để service đổi {@code positionCatalogId} thành slug. */
    private void givenPositionCatalog(Long positionId, String slug) {
        when(positionCatalogRepository.findAllById(any())).thenReturn(List.of(
                PositionCatalog.builder().id(positionId).title(slug).slug(slug).active(true).build()));
    }

    /** Stub CV hiện tại (cấp bậc mục tiêu + danh sách kỹ năng) như {@code PositionRecommendationServiceImpl} đọc. */
    private void givenCv(String targetLevel, String... skillNames) {
        UserCv cv = UserCv.builder().id(CV_ID).targetLevel(targetLevel).build();
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        when(userSkillRepository.findByCvId(CV_ID)).thenReturn(Arrays.stream(skillNames)
                .map(name -> UserSkill.builder().cv(cv).skillName(name).build())
                .toList());
    }

    /** JD gắn vị trí chuẩn trong catalog (dữ liệu do STAFF nhập qua API admin). */
    private JobDescription catalogJob(Long id, String title, Long positionCatalogId, String level) {
        return JobDescription.builder()
                .id(id)
                .title(title)
                .companyName("Công ty " + id)
                .position(title)
                .positionCatalogId(positionCatalogId)
                .experienceLevel(level)
                .status(JobStatus.OPEN)
                .build();
    }

    /** JD cũ/import chỉ có chuỗi vị trí tự do, chưa gán {@code positionCatalogId}. */
    private JobDescription job(Long id, String title, String position, String level) {
        return JobDescription.builder()
                .id(id)
                .title(title)
                .companyName("Công ty " + id)
                .position(position)
                .experienceLevel(level)
                .status(JobStatus.OPEN)
                .build();
    }

    /** Bộ kỹ năng của JD với khóa chuẩn hóa giống {@code JdSkillSetServiceImpl}. */
    private JdSkillSetService.View skills(Long jobId, List<String> needHave, List<String> goodToHave) {
        return new JdSkillSetService.View(jobId, refs(needHave), refs(goodToHave), false);
    }

    private List<JdSkillRef> refs(List<String> names) {
        return names.stream()
                .map(name -> JdSkillRef.builder().key(SkillMatcher.normalize(name)).name(name).build())
                .toList();
    }

    private JdRecommendationResponse rowOf(List<JdRecommendationResponse> rows, Long jobId) {
        return rows.stream()
                .filter(row -> Objects.equals(row.getJobId(), jobId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Không có JD " + jobId + " trong kết quả"));
    }
}
