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
 * Gợi ý JD theo NEED HAVE / GOOD TO HAVE: phần CHUNG tính bằng phép giao 100% trên nhóm vị trí + level
 * (chỉ trên các JD có bộ kỹ năng thật), điểm theo trọng số 3/1, định danh {@code NOTHING} cho JD không
 * có yêu cầu đặc biệt, và thứ tự xếp hạng phải tất định giữa hai lần gọi trên cùng dữ liệu.
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class JdMatchServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long CV_ID = 11L;
    private static final Long POSITION_ID = 100L;
    private static final Long OTHER_POSITION_ID = 200L;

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

        // Assert: CHUNG đúng bằng giao 100% — chỉ "Java"; 9 yêu cầu còn lại vẫn là RIÊNG của mỗi JD
        assertThat(result).hasSize(2);
        assertThat(result).allSatisfy(row -> {
            assertThat(row.getNeedHaveCount()).isEqualTo(10);
            assertThat(row.getGoodToHaveCount()).isZero();
            assertThat(row.getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
            assertThat(row.getBuckets().getNeedHaveCommon().getMissing()).isEmpty();
            assertThat(row.getBuckets().getNeedHaveCommon().getTotalCount()).isEqualTo(1);
            assertThat(row.getBuckets().getNeedHaveSpecific().getMissing()).hasSize(9);
            assertThat(row.getBuckets().getNeedHaveSpecific().getTotalCount()).isEqualTo(9);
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

        // Assert: hạ xuống nhóm theo vị trí nên vẫn có CHUNG là "Java" và "SQL" cho cả hai JD
        assertThat(rowOf(result, 1L).getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
        assertThat(rowOf(result, 1L).getBuckets().getNeedHaveCommon().getMissing()).containsExactly("SQL");
        assertThat(rowOf(result, 2L).getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
        assertThat(rowOf(result, 2L).getBuckets().getNeedHaveCommon().getMissing()).containsExactly("SQL");
        assertThat(rowOf(result, 2L).getBuckets().getNeedHaveSpecific().getMissing()).containsExactly("Kafka");
    }

    @Test
    void treatsEveryRequirementAsSpecificWhenGroupHasOnlyOneJd() {
        // Arrange: nhóm chỉ có 1 JD nên không thể có phần CHUNG
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        givenOpenJobs(catalogJob(1L, "Backend Java Engineer", POSITION_ID, "MID"));
        givenSkillSets(Map.of(1L, skills(1L, List.of("Java", "Docker", "SQL"), List.of())));
        givenCv("MIDDLE", "Python");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: toàn bộ NEED HAVE là RIÊNG, không khớp kỹ năng nào nên điểm 0
        JdRecommendationResponse row = result.get(0);
        assertThat(row.getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
        assertThat(row.getBuckets().getNeedHaveSpecific().getMissing()).containsExactly("Java", "Docker", "SQL");
        assertThat(row.getBuckets().getNeedHaveSpecific().getMatched()).isEmpty();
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
        assertThat(row.getBuckets().getNeedHaveSpecific().getMatched()).containsExactly("Java");
        assertThat(row.getBuckets().getNeedHaveSpecific().getMissing()).containsExactly("Docker");
        assertThat(row.getBuckets().getGoodToHave().getMatched()).containsExactly("Kubernetes");
        assertThat(row.getBuckets().getGoodToHave().getMissing()).isEmpty();
        assertThat(row.isMeetsAllNeedHave()).isFalse();
    }

    @Test
    void exposesGroupIdCountsAndBucketsInOneRow() {
        // Arrange: một JD đủ dữ liệu để kiểm toàn bộ hợp đồng response của spec
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        givenOpenJobs(catalogJob(1L, "Backend Java Engineer", POSITION_ID, "SENIOR"));
        givenSkillSets(Map.of(1L, skills(1L, List.of("Java", "Docker"), List.of("Kubernetes", "Kafka"))));
        givenCv("MIDDLE", "Java", "Kubernetes");

        // Act
        JdRecommendationResponse row = service.recommend(USER_ID, 10, false).get(0);

        // Assert: groupId = goodToHaveKey@positionKey, counts đếm đúng, mỗi rổ có matched + missing
        assertThat(row.getGroupId()).isEqualTo("kafka|kubernetes@backend java engineer");
        assertThat(row.getGoodToHaveKey()).isEqualTo("kafka|kubernetes");
        assertThat(row.getPositionKey()).isEqualTo("backend java engineer");
        assertThat(row.getTargetLevel()).isEqualTo("MIDDLE");
        assertThat(row.getNeedHaveCount()).isEqualTo(2);
        assertThat(row.getGoodToHaveCount()).isEqualTo(2);
        assertThat(row.getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
        assertThat(row.getBuckets().getNeedHaveSpecific().getMatched()).containsExactly("Java");
        assertThat(row.getBuckets().getNeedHaveSpecific().getMatchedCount()).isEqualTo(1);
        assertThat(row.getBuckets().getGoodToHave().getMatched()).containsExactly("Kubernetes");
        assertThat(row.getBuckets().getGoodToHave().getMissing()).containsExactly("Kafka");
        assertThat(row.getBuckets().getGoodToHave().getTotalCount()).isEqualTo(2);
    }

    @Test
    void scoresNothingAndRanksLastWhenJdHasNoNeedHave() {
        // Arrange: 1 JD cũ chưa có NEED HAVE và 1 JD đầy đủ khớp 100%
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription legacy = catalogJob(1L, "Legacy JD", POSITION_ID, "MID");
        JobDescription complete = catalogJob(2L, "Fresh JD", POSITION_ID, "MID");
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
        assertThat(legacyRow.getNeedHaveCount()).isZero();
        assertThat(legacyRow.getGoodToHaveCount()).isZero();
        assertThat(legacyRow.isMeetsAllNeedHave()).isTrue();
        assertThat(legacyRow.getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
        assertThat(legacyRow.getBuckets().getNeedHaveSpecific().getTotalCount()).isZero();
        assertThat(legacyRow.getBuckets().getGoodToHave().getTotalCount()).isZero();
        assertThat(legacyRow.getGoodToHaveKey()).isEqualTo("NOTHING");
    }

    @Test
    void identifiesGoodToHaveSetAsNothingWhenEmpty() {
        // Arrange: một JD không có GOOD TO HAVE, một JD có 2 kỹ năng "có thể có"
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription nothing = catalogJob(1L, "No Extras", POSITION_ID, "MID");
        JobDescription extras = catalogJob(2L, "With Extras", POSITION_ID, "MID");
        givenOpenJobs(nothing, extras);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java"), List.of()),
                2L, skills(2L, List.of("Java"), List.of("Kubernetes", "Docker"))));
        givenCv("MIDDLE", "Java", "Kubernetes", "Docker");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: rỗng ⇒ "NOTHING"; có dữ liệu ⇒ khóa đã sắp xếp nối bằng dấu |
        assertThat(rowOf(result, 1L).getGoodToHaveKey()).isEqualTo("NOTHING");
        assertThat(rowOf(result, 1L).getGroupId()).isEqualTo("NOTHING@backend java engineer");
        assertThat(rowOf(result, 2L).getGoodToHaveKey()).isEqualTo("docker|kubernetes");
        assertThat(rowOf(result, 2L).getBuckets().getGoodToHave().getMatched())
                .containsExactly("Kubernetes", "Docker");
    }

    @Test
    void excludesLegacyJdFromCommonIntersection() {
        // Arrange: 2 JD có bộ kỹ năng thật (chung duy nhất "Java") và 1 JD legacy suy từ requiredSkills
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription first = catalogJob(1L, "A Backend", POSITION_ID, "MID");
        JobDescription second = catalogJob(2L, "B Backend", POSITION_ID, "MID");
        JobDescription legacy = catalogJob(3L, "C Backend (import cũ)", POSITION_ID, "MID");
        givenOpenJobs(first, second, legacy);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "SQL"), List.of()),
                2L, skills(2L, List.of("Java", "Kafka"), List.of()),
                3L, legacySkills(3L, List.of("Java", "SQL", "Kafka"))));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: CHUNG chỉ tính trên 2 JD thật; JD legacy vẫn được chấm điểm nhưng toàn bộ là RIÊNG
        assertThat(rowOf(result, 1L).getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
        assertThat(rowOf(result, 2L).getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
        assertThat(rowOf(result, 3L).getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
        assertThat(rowOf(result, 3L).getBuckets().getNeedHaveSpecific().getMatched()).containsExactly("Java");
        assertThat(rowOf(result, 3L).getScore()).isNotNull();
    }

    @Test
    void leavesCommonEmptyWhenLessThanTwoRealJdRemainInGroup() {
        // Arrange: cùng nhóm nhưng chỉ 1 JD có bộ kỹ năng thật, JD còn lại là dữ liệu legacy
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription real = catalogJob(1L, "A Backend", POSITION_ID, "MID");
        JobDescription legacy = catalogJob(2L, "B Backend (import cũ)", POSITION_ID, "MID");
        givenOpenJobs(real, legacy);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "SQL"), List.of()),
                2L, legacySkills(2L, List.of("Java", "SQL"))));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: sau khi loại fallback nhóm còn 1 JD nên CHUNG rỗng, tất cả NEED HAVE là RIÊNG
        assertThat(result).allSatisfy(row -> {
            assertThat(row.getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
            assertThat(row.getBuckets().getNeedHaveSpecific().getTotalCount()).isEqualTo(2);
        });
    }

    @Test
    void usesUnderscorePositionKeyWhenCatalogIdIsMissing() {
        // Arrange: 2 JD có chuỗi vị trí giống nhau nhưng chưa gán positionCatalogId (JD import cũ)
        givenOpenJobs(
                job(1L, "Backend Java", "Backend Java Engineer", "MID"),
                job(2L, "Backend Java (2)", "Backend Java Engineer", "MID"));
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "SQL"), List.of()),
                2L, skills(2L, List.of("Java"), List.of())));
        givenCv("MIDDLE", "Java");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: không fallback chuỗi vị trí tự do ⇒ positionKey "_" và không có phần CHUNG nào
        assertThat(result).allSatisfy(row -> {
            assertThat(row.getPositionKey()).isEqualTo("_");
            assertThat(row.getBuckets().getNeedHaveCommon().getTotalCount()).isZero();
        });
        assertThat(result).extracting(JdRecommendationResponse::getGroupId)
                .containsOnly("NOTHING@_");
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
        assertThat(grouped).extracting(JdRecommendationResponse::getGroupId)
                .containsExactly("kubernetes@backend java engineer", "redis@backend java engineer");
        assertThat(grouped).extracting(JdRecommendationResponse::getJobId).containsExactly(1L, 3L);
    }

    @Test
    void keepsNothingJdsOfDifferentPositionsWhenGrouping() {
        // Arrange: 2 JD đều không có GOOD TO HAVE nhưng ở 2 vị trí chuẩn khác nhau
        givenPositionCatalog(Map.of(POSITION_ID, "backend-java-engineer",
                OTHER_POSITION_ID, "data-engineer"));
        givenOpenJobs(
                catalogJob(1L, "Backend Java", POSITION_ID, "MID"),
                catalogJob(2L, "Data Engineer", OTHER_POSITION_ID, "MID"));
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
        assertThat(grouped).extracting(JdRecommendationResponse::getPositionKey)
                .containsExactlyInAnyOrder("backend java engineer", "data engineer");
    }

    @Test
    void appliesLimitAfterGrouping() {
        // Arrange: nhóm "kubernetes" có 2 JD điểm cao hơn, nhóm "redis" chỉ 1 JD điểm thấp hơn
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        givenOpenJobs(
                catalogJob(1L, "A Backend", POSITION_ID, "MID"),
                catalogJob(2L, "B Backend", POSITION_ID, "MID"),
                catalogJob(3L, "C Backend", POSITION_ID, "MID"));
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
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        JobDescription broad = catalogJob(1L, "A Broad Backend", POSITION_ID, "MID");
        JobDescription narrow = catalogJob(2L, "B Narrow Backend", POSITION_ID, "MID");
        givenOpenJobs(broad, narrow);
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Docker", "Kafka", "Redis",
                        "AWS", "Go", "Rust", "PHP"), List.of()),
                2L, skills(2L, List.of("Java", "Python"), List.of())));
        givenCv("MIDDLE", "Java", "Docker", "Kafka", "Redis");

        // Act
        List<JdRecommendationResponse> result = service.recommend(USER_ID, 10, false);

        // Assert: bằng điểm thì JD nhiều yêu cầu hơn (needHaveCount + goodToHaveCount) đứng trước
        assertThat(result).extracting(JdRecommendationResponse::getJobId).containsExactly(1L, 2L);
        assertThat(result).extracting(JdRecommendationResponse::getScore).containsExactly(50.0, 50.0);
        assertThat(result.get(0).getNeedHaveCount() + result.get(0).getGoodToHaveCount()).isEqualTo(8);
    }

    @Test
    void breaksFullTiesByTitleThenJobId() {
        // Arrange: 3 JD cùng điểm, cùng số yêu cầu; 2 JD trùng tiêu đề (khác id), 1 JD tiêu đề khác
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        givenOpenJobs(
                catalogJob(9L, "Backend Developer", POSITION_ID, "MID"),
                catalogJob(3L, "Backend Developer", POSITION_ID, "MID"),
                catalogJob(5L, "alpha backend", POSITION_ID, "MID"));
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
        // Arrange: user chưa upload CV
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
    void returnsDetailWithSameBucketSplitAsList() {
        // Arrange: 2 JD cùng vị trí + level, NEED HAVE chung duy nhất "Java"
        givenPositionCatalog(POSITION_ID, "backend-java-engineer");
        givenOpenJobs(
                catalogJob(1L, "Backend Java Engineer", POSITION_ID, "MID"),
                catalogJob(2L, "Backend Java Engineer (Data)", POSITION_ID, "MID"));
        givenSkillSets(Map.of(
                1L, skills(1L, List.of("Java", "Spring Boot"), List.of("Docker")),
                2L, skills(2L, List.of("Java", "SQL"), List.of())));
        givenCv("MIDDLE", "Java", "Docker");

        // Act
        JdRecommendationResponse detail = service.match(USER_ID, 1L);

        // Assert: chi tiết dùng đúng ngữ cảnh nhóm như danh sách nên bucket CHUNG không lệch
        assertThat(detail.getJobId()).isEqualTo(1L);
        assertThat(detail.getBuckets().getNeedHaveCommon().getMatched()).containsExactly("Java");
        assertThat(detail.getBuckets().getNeedHaveSpecific().getMatched()).isEmpty();
        assertThat(detail.getBuckets().getNeedHaveSpecific().getMissing()).containsExactly("Spring Boot");
        assertThat(detail.getBuckets().getGoodToHave().getMatched()).containsExactly("Docker");
        assertThat(detail.getGoodToHaveKey()).isEqualTo("docker");
        assertThat(detail.isMeetsAllNeedHave()).isFalse();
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
        givenPositionCatalog(Map.of(positionId, slug));
    }

    private void givenPositionCatalog(Map<Long, String> slugById) {
        when(positionCatalogRepository.findAllById(any())).thenReturn(slugById.entrySet().stream()
                .map(entry -> PositionCatalog.builder()
                        .id(entry.getKey())
                        .title(entry.getValue())
                        .slug(entry.getValue())
                        .active(true)
                        .build())
                .toList());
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

    /** Bộ kỹ năng suy ra từ {@code requiredSkills} của JD cũ — cờ fallback bật. */
    private JdSkillSetService.View legacySkills(Long jobId, List<String> needHave) {
        return new JdSkillSetService.View(jobId, refs(needHave), List.of(), true);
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
