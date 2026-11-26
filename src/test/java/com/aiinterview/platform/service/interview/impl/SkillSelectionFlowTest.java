package com.aiinterview.platform.service.interview.impl;

import com.aiinterview.platform.model.dto.response.SkillOptionResponse;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.entity.UserSkill;
import com.aiinterview.platform.model.enums.DifficultyLevel;
import com.aiinterview.platform.model.enums.ProficiencyLevel;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Bước 1 của luồng study (spec 2026-11-24 §7.10): danh sách skill gợi ý lấy từ CV,
 * cap 8 dòng, 3 dòng đầu {@code recommended = true}, dedupe theo {@code SkillKeys.normalize},
 * sort theo tên (không tự chế điểm phù hợp).
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class SkillSelectionFlowTest {

    private static final long USER_ID = 4L;
    private static final long CV_ID = 8L;

    private UserCvRepository userCvRepository;
    private UserSkillRepository userSkillRepository;
    private SkillOptionServiceImpl service;

    @BeforeEach
    void setUp() {
        userCvRepository = mock(UserCvRepository.class);
        userSkillRepository = mock(UserSkillRepository.class);
        service = new SkillOptionServiceImpl(userCvRepository, userSkillRepository);
        setField(service, "optionLimit", 8);
    }

    @Test
    void returnsAnEmptyListWhenTheUserHasNoCv() {
        // Arrange: chưa upload CV
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.empty());

        // Act
        List<SkillOptionResponse> options = service.getSkillOptions(USER_ID);

        // Assert: không đoán skill, FE cho nhập tay
        assertThat(options).isEmpty();
        verifyNoInteractions(userSkillRepository);
    }

    @Test
    void capsTheListAtEightAndMarksOnlyTheTopThreeAsRecommended() {
        // Arrange: CV có 10 skill
        givenCvWithSkills(skills(10, ProficiencyLevel.INTERMEDIATE));

        // Act
        List<SkillOptionResponse> options = service.getSkillOptions(USER_ID);

        // Assert: đúng 8 dòng, 3 dòng đầu recommended, sort theo tên A-Z
        assertThat(options).hasSize(8);
        assertThat(options.subList(0, 3)).allSatisfy(option -> assertThat(option.getRecommended()).isTrue());
        assertThat(options.subList(3, 8)).allSatisfy(option -> assertThat(option.getRecommended()).isFalse());
        assertThat(options).extracting(SkillOptionResponse::getSkillName)
                .containsExactly("Skill0", "Skill1", "Skill2", "Skill3",
                        "Skill4", "Skill5", "Skill6", "Skill7");
    }

    @Test
    void dedupesSkillsByNormalizedKeyAndKeepsTheHigherProficiency() {
        // Arrange: hai dòng cùng skill sau normalize, level khác nhau
        givenCvWithSkills(List.of(
                skill("Docker", ProficiencyLevel.INTERMEDIATE, 1),
                skill(" docker ", ProficiencyLevel.EXPERT, 5)));

        // Act
        List<SkillOptionResponse> options = service.getSkillOptions(USER_ID);

        // Assert: còn 1 dòng, độ khó lấy từ dòng mạnh hơn
        assertThat(options).hasSize(1);
        SkillOptionResponse option = options.get(0);
        assertThat(option.getSkillKey()).isEqualTo("docker");
        assertThat(option.getSkillName()).isEqualTo("docker");
        assertThat(option.getSuggestedDifficulty()).isEqualTo(DifficultyLevel.ADVANCED);
        assertThat(option.getRecommended()).isTrue();
    }

    private void givenCvWithSkills(List<UserSkill> skills) {
        UserCv cv = UserCv.builder().fileName("cv.pdf").build();
        cv.setId(CV_ID);
        when(userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(USER_ID)).thenReturn(Optional.of(cv));
        when(userSkillRepository.findByCvId(CV_ID)).thenReturn(skills);
    }

    private List<UserSkill> skills(int count, ProficiencyLevel proficiency) {
        List<UserSkill> skills = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            skills.add(skill("Skill" + i, proficiency, i % 3));
        }
        return skills;
    }

    private UserSkill skill(String name, ProficiencyLevel proficiency, Integer years) {
        return UserSkill.builder()
                .skillName(name)
                .proficiencyLevel(proficiency)
                .yearsExperience(years)
                .build();
    }

    private void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Không set được field " + name, e);
        }
    }
}
