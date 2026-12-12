package com.aiinterview.platform.service.admin;

import com.aiinterview.platform.model.entity.SystemSetting;
import com.aiinterview.platform.model.enums.SettingDefinition;
import com.aiinterview.platform.model.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Snapshot tham số AI Interview đang có hiệu lực, dùng bởi luồng phỏng vấn thật.
 *
 * <p>Giá trị nằm trong {@code system_settings}; đọc qua cache ngắn để mỗi request
 * phỏng vấn không phải query DB. Admin lưu cấu hình thì gọi {@link #clearCache()}
 * để thay đổi có hiệu lực ngay, không cần restart.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AiRuntimeSettings {

    /** Cache ngắn: đủ để tránh query mỗi request, vẫn cập nhật nhanh khi admin sửa. */
    static final long CACHE_TTL_MILLIS = 30_000L;

    private static final List<SettingDefinition> KEYS = List.of(
            SettingDefinition.AI_INTERVIEW_ENABLED,
            SettingDefinition.AI_DEFAULT_QUESTION_COUNT,
            SettingDefinition.AI_MAX_ANSWER_SECONDS,
            SettingDefinition.AI_EVALUATOR_MODEL,
            SettingDefinition.AI_STT_ENABLED,
            SettingDefinition.AI_PROMPT_CONFIG);

    private final SystemSettingRepository settingRepository;

    private volatile Snapshot snapshot;
    private volatile long loadedAt;

    public boolean isInterviewEnabled() {
        return snapshot().interviewEnabled();
    }

    public int defaultQuestionCount() {
        return snapshot().defaultQuestionCount();
    }

    public int maxAnswerSeconds() {
        return snapshot().maxAnswerSeconds();
    }

    public boolean isSttEnabled() {
        return snapshot().sttEnabled();
    }

    public String evaluatorModel() {
        return snapshot().evaluatorModel();
    }

    public String promptConfig() {
        return snapshot().promptConfig();
    }

    /** Xoá cache; gọi sau khi admin ghi cấu hình AI. */
    public void clearCache() {
        snapshot = null;
    }

    private Snapshot snapshot() {
        Snapshot current = snapshot;
        if (current != null && System.currentTimeMillis() - loadedAt < CACHE_TTL_MILLIS) {
            return current;
        }
        synchronized (this) {
            Snapshot refreshed = snapshot;
            if (refreshed != null && System.currentTimeMillis() - loadedAt < CACHE_TTL_MILLIS) {
                return refreshed;
            }
            Snapshot loaded = load();
            snapshot = loaded;
            loadedAt = System.currentTimeMillis();
            return loaded;
        }
    }

    private Snapshot load() {
        Map<String, String> stored;
        try {
            stored = settingRepository.findBySettingKeyIn(KEYS.stream().map(SettingDefinition::getKey).toList())
                    .stream()
                    .collect(Collectors.toMap(SystemSetting::getSettingKey,
                            row -> row.getSettingValue() == null ? "" : row.getSettingValue()));
        } catch (RuntimeException e) {
            // DB lỗi tạm thời không được làm sập phỏng vấn: dùng mặc định an toàn.
            log.warn("ai.runtime_settings.load_failed — dùng giá trị mặc định: {}", e.getMessage());
            stored = Map.of();
        }

        int defaultQuestionCount = parsePositiveInt(
                text(stored, SettingDefinition.AI_DEFAULT_QUESTION_COUNT), 5);
        int maxAnswerSeconds = parsePositiveInt(
                text(stored, SettingDefinition.AI_MAX_ANSWER_SECONDS), 180);
        return new Snapshot(
                parseBool(text(stored, SettingDefinition.AI_INTERVIEW_ENABLED), true),
                defaultQuestionCount,
                maxAnswerSeconds,
                parseBool(text(stored, SettingDefinition.AI_STT_ENABLED), true),
                text(stored, SettingDefinition.AI_EVALUATOR_MODEL),
                text(stored, SettingDefinition.AI_PROMPT_CONFIG));
    }

    private static String text(Map<String, String> stored, SettingDefinition definition) {
        String value = stored.get(definition.getKey());
        return value == null ? definition.getDefaultValue() : value;
    }

    private static boolean parseBool(String value, boolean fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return Boolean.parseBoolean(value);
    }

    private static int parsePositiveInt(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private record Snapshot(boolean interviewEnabled, int defaultQuestionCount, int maxAnswerSeconds,
                            boolean sttEnabled, String evaluatorModel, String promptConfig) {
    }
}
