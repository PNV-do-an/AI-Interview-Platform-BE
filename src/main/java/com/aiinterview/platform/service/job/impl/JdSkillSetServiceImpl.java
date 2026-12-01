package com.aiinterview.platform.service.job.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.util.JdSkillCodec;
import com.aiinterview.platform.common.util.JobTextSanitizer;
import com.aiinterview.platform.common.util.SkillMatcher;
import com.aiinterview.platform.model.dto.JdSkillRef;
import com.aiinterview.platform.model.entity.JdSkillSet;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.repository.JdSkillSetRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.service.job.JdSkillSetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Chuẩn hóa và đọc hai bộ kỹ năng của JD.
 *
 * <p>Quy ước: khóa dùng để so khớp lấy từ {@link SkillMatcher#normalize(String)} — cùng hàm đang dùng
 * cho {@code position_required_skill.skill_key}, nên JD và catalog không lệch luật chuẩn hóa. Tên
 * hiển thị giữ nguyên lần xuất hiện đầu tiên để STAFF thấy đúng cái mình gõ.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class JdSkillSetServiceImpl implements JdSkillSetService {

    /** Dữ liệu cũ (import TopCV) chỉ có một chuỗi kỹ năng, phải tự tách theo cả dấu phẩy, chấm phẩy, gạch dọc. */
    private static final String SKILL_SEPARATOR = "[,;|]";

    private final JdSkillSetRepository jdSkillSetRepository;
    private final JobDescriptionRepository jobDescriptionRepository;

    @Override
    @Transactional
    public View save(Long jobId, List<String> needHave, List<String> goodToHave) {
        List<JdSkillRef> need = normalizeSet(needHave);
        List<JdSkillRef> good = normalizeSet(goodToHave);

        // Một kỹ năng chỉ thuộc một bộ: nếu STAFF nhập trùng thì giữ ở GOOD TO HAVE để phần bắt buộc
        // không bị đếm hai lần khi chấm điểm.
        Set<String> goodKeys = good.stream().map(JdSkillRef::getKey).collect(Collectors.toSet());
        need.removeIf(ref -> goodKeys.contains(ref.getKey()));
        if (need.isEmpty()) {
            throw new BadRequestException("JD cần ít nhất một kỹ năng NEED HAVE");
        }

        JdSkillSet entity = jdSkillSetRepository.findByJobId(jobId)
                .orElseGet(() -> JdSkillSet.builder().jobId(jobId).build());
        entity.setNeedHave(JdSkillCodec.encode(need));
        entity.setGoodToHave(JdSkillCodec.encode(good));
        JdSkillSet saved = jdSkillSetRepository.save(entity);

        log.info("jd skill set saved: job={} needHave={} goodToHave={}", jobId, need.size(), good.size());
        return new View(saved.getJobId(), need, good, false);
    }

    @Override
    @Transactional(readOnly = true)
    public View resolve(Long jobId) {
        if (jobId == null) {
            return new View(null, List.of(), List.of(), true);
        }
        return jdSkillSetRepository.findByJobId(jobId)
                .map(entity -> toView(entity, false))
                .orElseGet(() -> jobDescriptionRepository.findById(jobId)
                        .map(this::legacyView)
                        .orElseGet(() -> new View(jobId, List.of(), List.of(), true)));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, View> resolveAll(Collection<Long> jobIds) {
        if (jobIds == null || jobIds.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = jobIds.stream().filter(Objects::nonNull).distinct().toList();
        Map<Long, JdSkillSet> stored = jdSkillSetRepository.findByJobIdIn(ids).stream()
                .collect(Collectors.toMap(JdSkillSet::getJobId, Function.identity(), (first, second) -> first));

        Map<Long, View> result = new LinkedHashMap<>();
        List<Long> missing = new ArrayList<>();
        for (Long id : ids) {
            JdSkillSet entity = stored.get(id);
            if (entity != null) {
                result.put(id, toView(entity, false));
            } else {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            Map<Long, JobDescription> jobs = jobDescriptionRepository.findAllById(missing).stream()
                    .collect(Collectors.toMap(JobDescription::getId, Function.identity()));
            int derived = 0;
            for (Long id : missing) {
                JobDescription job = jobs.get(id);
                View view = job == null
                        ? new View(id, List.of(), List.of(), true)
                        : legacyView(job);
                if (!view.needHave().isEmpty()) {
                    derived++;
                }
                result.put(id, view);
            }
            if (derived > 0) {
                // Đếm để biết còn bao nhiêu JD chưa được STAFF nhập bộ kỹ năng (dữ liệu import cũ).
                log.warn("jd skill set fallback to requiredSkills: jobs={}", derived);
            }
        }
        return result;
    }

    private View toView(JdSkillSet entity, boolean fallback) {
        return new View(entity.getJobId(), JdSkillCodec.decode(entity.getNeedHave()),
                JdSkillCodec.decode(entity.getGoodToHave()), fallback);
    }

    private View legacyView(JobDescription job) {
        List<String> rawNames = job.getRequiredSkills() == null || job.getRequiredSkills().isBlank()
                ? List.of()
                : List.of(job.getRequiredSkills().split(SKILL_SEPARATOR));
        return new View(job.getId(), normalizeSet(rawNames), List.of(), true);
    }

    /**
     * Chuẩn hóa tên, bỏ rỗng, gộp trùng theo khóa và giữ thứ tự STAFF nhập.
     *
     * <p>Tên được bỏ thẻ HTML trước khi trim/normalize vì tên kỹ năng cũng là dữ liệu hiển thị: nếu
     * STAFF dán {@code <script>} vào ô kỹ năng thì nó sẽ theo response ra màn hình ứng viên.</p>
     */
    private static List<JdSkillRef> normalizeSet(Collection<String> rawNames) {
        if (rawNames == null) {
            return new ArrayList<>();
        }
        Map<String, JdSkillRef> byKey = new LinkedHashMap<>();
        for (String raw : rawNames) {
            if (raw == null) {
                continue;
            }
            String name = JobTextSanitizer.stripTags(raw).trim();
            if (name.isEmpty()) {
                continue;
            }
            String key = SkillMatcher.normalize(name);
            if (key.isEmpty()) {
                continue;
            }
            byKey.putIfAbsent(key, JdSkillRef.builder().key(key).name(name).build());
        }
        return new ArrayList<>(byKey.values());
    }
}
