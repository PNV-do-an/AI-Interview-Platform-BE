package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.common.util.LevelRank;
import com.aiinterview.platform.common.util.SkillKeys;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.dto.response.JdRecommendationResponse;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.PositionCatalog;
import com.aiinterview.platform.model.entity.UserCv;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.PositionCatalogRepository;
import com.aiinterview.platform.model.repository.UserCvRepository;
import com.aiinterview.platform.model.repository.UserSkillRepository;
import com.aiinterview.platform.service.job.JdMatchService;
import com.aiinterview.platform.service.job.JdSkillSetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Chấm điểm JD đang mở theo bộ kỹ năng NEED HAVE / GOOD TO HAVE so với kỹ năng trong CV.
 *
 * <p>Ba điểm cốt lõi của nghiệp vụ:</p>
 * <ul>
 *   <li>Phần NEED HAVE "chung" được tính lại mỗi lần đọc bằng phép giao tập khóa của các JD cùng
 *       nhóm ({@code positionKey + level}, hạ xuống {@code positionKey} khi nhóm chưa đủ 2 JD) — không
 *       có bảng, cột hay job định kỳ nào, nên thêm/đóng một JD là kết quả đổi ngay.</li>
 *   <li>Điểm là độ khớp <b>yêu cầu</b> theo trọng số (NEED HAVE 3, GOOD TO HAVE 1), không phải điểm
 *       năng lực; JD chưa có NEED HAVE thì điểm null và xếp cuối thay vì làm hỏng cả danh sách.</li>
 *   <li>Không lọc theo NEED HAVE lẫn level: JD thiếu yêu cầu vẫn được gợi ý kèm cờ cảnh báo.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class JdMatchServiceImpl implements JdMatchService {

    /** CV chưa scan hoặc scan không ra kỹ năng — khác luồng cũ (trả danh sách rỗng) là có chủ đích. */
    private static final String SCAN_CV_FIRST_MESSAGE = "Hãy Scan CV trước";

    /** GOOD TO HAVE rỗng nghĩa là JD "không có yêu cầu đặc biệt". */
    private static final String NOTHING_KEY = "NOTHING";

    /** Giá trị thay thế cho phần nhóm bị thiếu (chưa gán vị trí, chưa khai level). */
    private static final String EMPTY_PART = "_";

    private static final String KEY_SEPARATOR = "|";

    private static final String GROUP_SEPARATOR = "@";

    private static final int MIN_LIMIT = 1;

    private static final int MAX_LIMIT = 50;

    /**
     * Thứ tự xếp hạng tất định: điểm giảm dần (null cuối) → tổng số yêu cầu giảm dần → lệch level
     * tăng dần (null cuối) → tiêu đề tăng dần → id tăng dần. Không có bước cuối theo id thì hai lần
     * gọi trên cùng dữ liệu có thể trả thứ tự khác nhau khi các tiêu chí trước bằng hết.
     */
    private static final Comparator<JdRecommendationResponse> RANKING_ORDER = Comparator
            .comparing(JdRecommendationResponse::getScore,
                    Comparator.nullsLast(Comparator.<Double>reverseOrder()))
            .thenComparing(Comparator.comparingInt(JdRecommendationResponse::getRequirementCount).reversed())
            .thenComparingInt(item -> item.getLevelGap() == null ? Integer.MAX_VALUE : Math.abs(item.getLevelGap()))
            .thenComparing(JdRecommendationResponse::getTitle,
                    Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
            .thenComparing(JdRecommendationResponse::getJobId);

    private final JobDescriptionRepository jobDescriptionRepository;
    private final PositionCatalogRepository positionCatalogRepository;
    private final JdSkillSetService jdSkillSetService;
    private final UserCvRepository userCvRepository;
    private final UserSkillRepository userSkillRepository;

    /** Trọng số NEED HAVE; hạ xuống 0 được nhưng khi đó công thức vô nghĩa nên mặc định 3. */
    @Value("${app.jd-match.need-weight:3}")
    private int needWeight = 3;

    /** Trọng số GOOD TO HAVE — cố ý nhẹ hơn NEED HAVE để kỹ năng bắt buộc quyết định thứ hạng. */
    @Value("${app.jd-match.good-weight:1}")
    private int goodWeight = 1;

    @Override
    @Transactional(readOnly = true)
    public List<JdRecommendationResponse> recommend(Long userId, int limit, boolean group) {
        long startedAt = System.currentTimeMillis();
        // Nạp CV trước: chưa scan thì thoát ngay, không tốn query JD nào.
        CvProfile profile = loadCvProfile(userId);
        List<JobDescription> openJobs = loadOpenJobs();

        List<JdRecommendationResponse> ranked = rank(openJobs, profile);
        List<JdRecommendationResponse> diversified = group ? collapseByGroup(ranked) : ranked;
        int safeLimit = Math.max(MIN_LIMIT, Math.min(limit, MAX_LIMIT));
        // Cắt sau khi nhóm để bật group=true không trả thiếu dòng.
        List<JdRecommendationResponse> served = diversified.stream().limit(safeLimit).toList();

        log.info("jd recommendation user={} scanned={} served={} groups={} groupMode={} elapsedMs={}",
                userId, openJobs.size(), served.size(), diversified.size(), group,
                System.currentTimeMillis() - startedAt);
        return served;
    }

    @Override
    @Transactional(readOnly = true)
    public JdRecommendationResponse match(Long userId, Long jobId) {
        List<JobDescription> openJobs = loadOpenJobs();
        // Kiểm tra JD trước để JD không công khai luôn là 404, kể cả khi ứng viên chưa scan CV.
        JobDescription job = openJobs.stream()
                .filter(candidate -> Objects.equals(candidate.getId(), jobId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy JD: " + jobId));
        CvProfile profile = loadCvProfile(userId);

        return rank(openJobs, profile).stream()
                .filter(item -> Objects.equals(item.getJobId(), job.getId()))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy JD: " + jobId));
    }

    /** Chỉ lấy JD đang công khai và chưa xoá mềm; sắp theo id để nhóm CHUNG không phụ thuộc thứ tự DB trả về. */
    private List<JobDescription> loadOpenJobs() {
        return jobDescriptionRepository.findByStatusAndDeletedAtIsNullOrderByIdAsc(JobStatus.OPEN);
    }

    /**
     * Hồ sơ chấm điểm của CV mới nhất: tập khóa đã mở rộng ("MySQL" cộng thêm "sql", "HTML/CSS" tách
     * đôi) và cấp bậc mục tiêu. CV chưa có kỹ năng nào thì dừng bằng 400 để FE nhắc ứng viên scan CV.
     */
    private CvProfile loadCvProfile(Long userId) {
        UserCv cv = userCvRepository.findTopByUserIdOrderByUpdatedAtDesc(userId).orElse(null);
        if (cv == null) {
            log.info("jd recommendation skipped: user={} has no CV", userId);
            throw new BadRequestException(SCAN_CV_FIRST_MESSAGE);
        }
        Set<String> skillKeys = userSkillRepository.findByCvId(cv.getId()).stream()
                .flatMap(skill -> SkillMatcher.cvKeys(skill.getSkillName()).stream())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (skillKeys.isEmpty()) {
            log.info("jd recommendation skipped: user={} CV has no skill", userId);
            throw new BadRequestException(SCAN_CV_FIRST_MESSAGE);
        }
        return new CvProfile(skillKeys, cv.getTargetLevel());
    }

    /** Chấm điểm toàn bộ JD rồi sắp xếp; giữ nguyên các JD điểm null ở cuối thay vì loại bỏ. */
    private List<JdRecommendationResponse> rank(List<JobDescription> jobs, CvProfile profile) {
        if (jobs.isEmpty()) {
            return List.of();
        }
        List<JdInput> inputs = loadInputs(jobs);
        Map<Long, Set<String>> commonKeys = commonNeedHaveKeys(inputs);

        List<JdRecommendationResponse> ranked = new ArrayList<>(inputs.size());
        for (JdInput input : inputs) {
            ranked.add(toResponse(input, commonKeys.getOrDefault(input.job().getId(), Set.of()), profile));
        }
        ranked.sort(RANKING_ORDER);
        return ranked;
    }

    /** Gom bộ kỹ năng và khóa vị trí của từng JD trong một lượt đọc (tránh N+1 trên từng JD). */
    private List<JdInput> loadInputs(List<JobDescription> jobs) {
        Map<Long, JdSkillSetService.View> skillSets =
                jdSkillSetService.resolveAll(jobs.stream().map(JobDescription::getId).toList());
        Map<Long, String> positionKeys = positionKeys(jobs);

        List<JdInput> inputs = new ArrayList<>(jobs.size());
        for (JobDescription job : jobs) {
            JdSkillSetService.View skills = skillSets.get(job.getId());
            List<JdSkillRef> needHave = skills == null ? List.of() : skills.needHave();
            List<JdSkillRef> goodToHave = skills == null ? List.of() : skills.goodToHave();
            inputs.add(new JdInput(job, positionKeys.getOrDefault(job.getId(), EMPTY_PART),
                    normalizeLevel(job.getExperienceLevel()), needHave, goodToHave, keysOf(needHave)));
        }
        return inputs;
    }

    /**
     * Khóa vị trí của từng JD: slug trong {@code position_catalog} (nạp một lượt theo
     * {@code positionCatalogId}), JD chưa gán vị trí chuẩn thì chuẩn hóa chuỗi {@code position}, còn
     * rỗng thì dùng {@code "_"}. Slug cũng đi qua {@link SkillKeys#normalize} để JD có vị trí chuẩn và
     * JD chỉ có chuỗi tự do của cùng một vị trí rơi vào cùng nhóm.
     */
    private Map<Long, String> positionKeys(List<JobDescription> jobs) {
        List<Long> catalogIds = jobs.stream()
                .map(JobDescription::getPositionCatalogId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, String> slugById = catalogIds.isEmpty() ? Map.of()
                : positionCatalogRepository.findAllById(catalogIds).stream()
                        .filter(position -> hasText(position.getSlug()))
                        .collect(Collectors.toMap(PositionCatalog::getId,
                                position -> SkillKeys.normalize(position.getSlug()), (first, second) -> first));

        Map<Long, String> keys = new LinkedHashMap<>();
        for (JobDescription job : jobs) {
            String key = job.getPositionCatalogId() == null ? null : slugById.get(job.getPositionCatalogId());
            if (!hasText(key)) {
                key = SkillKeys.normalize(job.getPosition());
            }
            keys.put(job.getId(), hasText(key) ? key : EMPTY_PART);
        }
        return keys;
    }

    /**
     * NEED HAVE chung của từng JD, tính lúc đọc: giao tập khóa NEED HAVE của các JD cùng nhóm.
     *
     * <p>Nhóm chặt là {@code positionKey + level}; nhóm chỉ có 1 JD thì hạ xuống gom theo
     * {@code positionKey} để hai JD cùng vị trí khác level vẫn có phần chung. JD chưa gán vị trí, và
     * nhóm vẫn chưa đủ 2 JD, thì toàn bộ NEED HAVE là RIÊNG.</p>
     */
    private Map<Long, Set<String>> commonNeedHaveKeys(List<JdInput> inputs) {
        Map<Long, Set<String>> common = new LinkedHashMap<>();
        Map<String, List<JdInput>> byPositionLevel = new LinkedHashMap<>();
        for (JdInput input : inputs) {
            common.put(input.job().getId(), Set.of());
            if (EMPTY_PART.equals(input.positionKey())) {
                // Chưa gán vị trí: không gom nhóm, tránh việc hai JD khác nhau cùng nhận một phần CHUNG.
                continue;
            }
            byPositionLevel.computeIfAbsent(input.positionKey() + KEY_SEPARATOR + input.level(),
                    key -> new ArrayList<>()).add(input);
        }

        List<JdInput> withoutGroup = new ArrayList<>();
        for (List<JdInput> group : byPositionLevel.values()) {
            if (group.size() < 2) {
                withoutGroup.addAll(group);
                continue;
            }
            Set<String> intersection = intersectNeedKeys(group);
            for (JdInput input : group) {
                common.put(input.job().getId(), intersection);
            }
        }
        if (withoutGroup.isEmpty()) {
            return common;
        }

        Map<String, List<JdInput>> byPosition = new LinkedHashMap<>();
        for (JdInput input : inputs) {
            if (!EMPTY_PART.equals(input.positionKey())) {
                byPosition.computeIfAbsent(input.positionKey(), key -> new ArrayList<>()).add(input);
            }
        }
        for (JdInput input : withoutGroup) {
            List<JdInput> group = byPosition.getOrDefault(input.positionKey(), List.of(input));
            if (group.size() >= 2) {
                common.put(input.job().getId(), intersectNeedKeys(group));
            }
        }
        return common;
    }

    /** Giao NEED HAVE của cả nhóm; nhóm 0/1 JD trả rỗng vì không có gì để so. */
    private Set<String> intersectNeedKeys(List<JdInput> group) {
        if (group.size() < 2) {
            return Set.of();
        }
        Set<String> intersection = new LinkedHashSet<>(group.get(0).needKeys());
        for (int index = 1; index < group.size(); index++) {
            intersection.retainAll(group.get(index).needKeys());
        }
        return intersection;
    }

    private JdRecommendationResponse toResponse(JdInput input, Set<String> commonKeys, CvProfile profile) {
        List<String> matchedNeed = new ArrayList<>();
        List<String> missingNeed = new ArrayList<>();
        List<String> commonNeed = new ArrayList<>();
        for (JdSkillRef ref : input.needHave()) {
            if (profile.skillKeys().contains(ref.getKey())) {
                matchedNeed.add(ref.getName());
            } else {
                missingNeed.add(ref.getName());
            }
            if (commonKeys.contains(ref.getKey())) {
                commonNeed.add(ref.getName());
            }
        }
        List<String> matchedGood = new ArrayList<>();
        for (JdSkillRef ref : input.goodToHave()) {
            if (profile.skillKeys().contains(ref.getKey())) {
                matchedGood.add(ref.getName());
            }
        }

        int needCount = input.needHave().size();
        int goodCount = input.goodToHave().size();
        return JdRecommendationResponse.builder()
                .jobId(input.job().getId())
                .title(input.job().getTitle())
                .companyName(input.job().getCompanyName())
                .position(input.job().getPosition())
                .positionKey(input.positionKey())
                .level(displayLevel(input.job().getExperienceLevel()))
                .levelGap(LevelRank.gap(input.level(), profile.targetLevel()))
                .score(score(needCount, matchedNeed.size(), goodCount, matchedGood.size()))
                .matchedNeedHave(matchedNeed)
                .missingNeedHave(missingNeed)
                .commonNeedHave(commonNeed)
                .matchedGoodToHave(matchedGood)
                .meetsAllNeedHave(missingNeed.isEmpty())
                .goodToHaveKey(goodToHaveKey(input.goodToHave()))
                .requirementCount(needCount + goodCount)
                .build();
    }

    /**
     * Điểm khớp theo trọng số, làm tròn 1 chữ số thập phân. JD không có NEED HAVE (dữ liệu cũ chưa
     * được STAFF bổ sung) trả null để xếp cuối thay vì chia cho 0 hoặc coi là 0 điểm.
     */
    private Double score(int needCount, int matchedNeedCount, int goodCount, int matchedGoodCount) {
        if (needCount == 0) {
            return null;
        }
        int denominator = needWeight * needCount + goodWeight * goodCount;
        if (denominator <= 0) {
            return null;
        }
        int numerator = needWeight * matchedNeedCount + goodWeight * matchedGoodCount;
        double raw = 100.0 * numerator / denominator;
        return Math.round(raw * 10) / 10.0;
    }

    /** Định danh bộ GOOD TO HAVE: khóa đã sắp xếp nối bằng {@code |}; rỗng thì là {@code NOTHING}. */
    private String goodToHaveKey(List<JdSkillRef> goodToHave) {
        String joined = goodToHave.stream()
                .map(JdSkillRef::getKey)
                .filter(key -> key != null && !key.isBlank())
                .distinct()
                .sorted()
                .collect(Collectors.joining(KEY_SEPARATOR));
        return joined.isEmpty() ? NOTHING_KEY : joined;
    }

    /** Mỗi khoá {@code goodToHaveKey@positionKey} giữ JD đứng đầu (điểm cao nhất) sau khi đã sắp xếp. */
    private List<JdRecommendationResponse> collapseByGroup(List<JdRecommendationResponse> ranked) {
        Map<String, JdRecommendationResponse> byGroup = new LinkedHashMap<>();
        for (JdRecommendationResponse item : ranked) {
            byGroup.putIfAbsent(item.getGoodToHaveKey() + GROUP_SEPARATOR + item.getPositionKey(), item);
        }
        return new ArrayList<>(byGroup.values());
    }

    /** Khóa level dùng để gom nhóm: trim + upper-case, rỗng thành {@code "_"} để vẫn gom được với nhau. */
    private String normalizeLevel(String rawLevel) {
        String level = rawLevel == null ? "" : rawLevel.trim();
        return level.isEmpty() ? EMPTY_PART : level.toUpperCase(Locale.ROOT);
    }

    /** Nhãn level trả cho FE: giữ nguyên cách STAFF/nguồn import ghi, rỗng thì null thay vì {@code "_"}. */
    private String displayLevel(String rawLevel) {
        return hasText(rawLevel) ? rawLevel.trim() : null;
    }

    private Set<String> keysOf(List<JdSkillRef> refs) {
        Set<String> keys = new LinkedHashSet<>();
        for (JdSkillRef ref : refs) {
            if (ref.getKey() != null && !ref.getKey().isBlank()) {
                keys.add(ref.getKey());
            }
        }
        return keys;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Dữ liệu CV cần cho việc chấm điểm: tập khóa kỹ năng và cấp bậc mục tiêu. */
    private record CvProfile(Set<String> skillKeys, String targetLevel) {
    }

    /** Một JD đã sẵn sàng chấm điểm: khóa nhóm, bộ kỹ năng và tập khóa NEED HAVE để tính giao. */
    private record JdInput(JobDescription job, String positionKey, String level, List<JdSkillRef> needHave,
                           List<JdSkillRef> goodToHave, Set<String> needKeys) {
    }
}
