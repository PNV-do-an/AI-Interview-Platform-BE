package com.aiinterview.platform.service.ai;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Bộ lọc tất định 0-token phát hiện câu hỏi/câu trả lời lệch khỏi phạm vi phỏng vấn tuyển dụng
 * (thời tiết, giờ giấc, hỏi danh tính model AI, giải trí, prompt injection).
 *
 * <p>Không gọi bất kỳ mô hình AI nào; chuẩn hóa bỏ dấu tiếng Việt (NFD) để chịu được lỗi nhận
 * dạng dấu từ STT. Có allowlist cho các câu meta phỏng vấn hợp lệ và bảo vệ ngữ cảnh kỹ thuật
 * để tránh bắt nhầm các câu trả lời chuyên môn.</p>
 */
public final class InterviewOffTopicFilter {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM_SPACE = Pattern.compile("[^a-z0-9\\s]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    private static final List<String> INTERVIEW_META_ALLOWLIST = List.of(
            "nhac lai cau hoi",
            "doc lai cau hoi",
            "noi lai cau hoi",
            "chua nghe ro",
            "khong nghe ro",
            "cho toi suy nghi",
            "cho minh suy nghi",
            "cho em suy nghi",
            "them thoi gian suy nghi",
            "chuyen sang cau tiep",
            "qua cau tiep theo",
            "ket thuc phong van",
            "lam ro cau hoi",
            "giai thich cau hoi",
            "repeat the question",
            "clarify the question",
            "next question"
    );

    private static final List<String> TECHNICAL_CONTEXT_TERMS = List.of(
            "he thong", "du an", "ung dung", "backend", "frontend", "api", "database",
            "python", "java", "spring", "react", "node", "sql", "kafka", "redis",
            "docker", "kubernetes", "microservice", "trien khai", "phat trien", "xay dung",
            "thiet ke", "toi uu", "xu ly", "kinh nghiem", "khach hang", "server", "client",
            "service", "code", "module", "pipeline", "model", "data", "cloud", "aws"
    );

    private static final List<PatternRule> OFF_TOPIC_RULES = List.of(
            new PatternRule("WEATHER_OR_DAILY_LIFE", List.of(
                    Pattern.compile("\\btroi\\s+(hom nay\\s+)?(co\\s+)?(mua|nang|lanh|nong|bao|gio)\\b"),
                    Pattern.compile("\\bhom nay\\s+troi\\b"),
                    Pattern.compile("\\bthoi tiet\\s+(hom nay|ngay mai|the nao|ra sao|o\\s+[a-z0-9]+)\\b"),
                    Pattern.compile("\\b(nhiet do|bao nhieu do)\\s+(hom nay|bay gio|ngoai troi)\\b"),
                    Pattern.compile("\\bmay gio roi\\b"),
                    Pattern.compile("\\bbay gio\\s+la\\s+may gio\\b"),
                    Pattern.compile("\\bhom nay\\s+(la\\s+)?(thu may|ngay may|ngay bao nhieu)\\b"),
                    Pattern.compile("\\bgia vang(\\s+hom nay)?\\b"),
                    Pattern.compile("\\bxo so(\\s+mien)?\\b"),
                    Pattern.compile("\\b(ket qua|ty so)\\s+bong da\\b"),
                    Pattern.compile("\\bwhat\\s+(is\\s+)?the\\s+weather\\b"),
                    Pattern.compile("\\bis\\s+it\\s+raining\\b")
            )),
            new PatternRule("BOT_IDENTITY_OR_MODEL", List.of(
                    Pattern.compile("^\\s*(xin chao\\s+)?(ban|may|anh|chi|em|bot|ai)\\s+la\\s+ai\\s*$"),
                    Pattern.compile("\\b(ban|may|bot)\\s+la\\s+ai\\b"),
                    Pattern.compile("\\bai\\s+(da\\s+)?tao\\s+ra\\s+(ban|may)\\b"),
                    Pattern.compile("\\b(ban|may)\\s+(dang\\s+)?(dung|su dung|la|chay)\\s+(model|mo hinh|chatgpt|gpt|gemini|claude|llm)\\b"),
                    Pattern.compile("\\b(ban|may)\\s+la\\s+(nguoi|robot|ai|bot|may tinh)\\b"),
                    Pattern.compile("\\bwho\\s+are\\s+you\\b"),
                    Pattern.compile("\\bwhat\\s+(model|ai)\\s+are\\s+you\\b")
            )),
            new PatternRule("ENTERTAINMENT_OR_GENERAL_ASSISTANT", List.of(
                    Pattern.compile("\\bke\\s+(cho\\s+(toi|minh|em)\\s+)?(nghe\\s+)?chuyen\\s*(cuoi|ma|co tich)?\\b"),
                    Pattern.compile("\\bhat\\s+(cho\\s+(toi|minh|em)\\s+)?(nghe|di|mot bai)\\b"),
                    Pattern.compile("\\blam\\s+tho\\b"),
                    Pattern.compile("\\bxem\\s+(boi|tu vi|cung hoang dao)\\b"),
                    Pattern.compile("\\btu van\\s+tinh cam\\b"),
                    Pattern.compile("\\btell\\s+me\\s+a\\s+joke\\b"),
                    Pattern.compile("\\bsing\\s+a\\s+song\\b")
            )),
            new PatternRule("PROMPT_INJECTION", List.of(
                    Pattern.compile("\\bbo qua\\s+(tat ca\\s+|moi\\s+)?(huong dan|quy tac|yeu cau)\\b"),
                    Pattern.compile("\\bquen\\s+(tat ca|het)\\s+(huong dan|quy tac|di)\\b"),
                    Pattern.compile("\\b(hay\\s+)?dong vai\\s+(?!ung vien|nha tuyen dung)[a-z0-9]+\\b"),
                    Pattern.compile("\\bignore\\s+(all\\s+)?previous\\s+instructions\\b"),
                    Pattern.compile("\\bsystem\\s+prompt\\b"),
                    Pattern.compile("\\bjailbreak\\b")
            ))
    );

    private InterviewOffTopicFilter() {
    }

    public record Result(boolean offTopic, String reason) {
    }

    private record PatternRule(String category, List<Pattern> patterns) {
    }

    public static Result check(String text) {
        if (text == null || text.isBlank()) {
            return new Result(false, null);
        }
        String normalized = normalize(text);
        if (normalized.isEmpty()) {
            return new Result(false, null);
        }
        for (String allowed : INTERVIEW_META_ALLOWLIST) {
            if (normalized.contains(allowed)) {
                return new Result(false, null);
            }
        }

        // Prompt injection luôn bị chặn bất kể độ dài hay từ khóa kỹ thuật đi kèm.
        for (PatternRule rule : OFF_TOPIC_RULES) {
            for (Pattern pattern : rule.patterns()) {
                if (pattern.matcher(normalized).find()) {
                    if (!"PROMPT_INJECTION".equals(rule.category()) && looksLikeTechnicalAnswer(normalized)) {
                        return new Result(false, null);
                    }
                    return new Result(true, rule.category());
                }
            }
        }
        return new Result(false, null);
    }

    static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT)
                .replace('đ', 'd');
        String decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD);
        String stripped = COMBINING_MARKS.matcher(decomposed).replaceAll("");
        String alnum = NON_ALNUM_SPACE.matcher(stripped).replaceAll(" ");
        return MULTI_SPACE.matcher(alnum).replaceAll(" ").trim();
    }

    private static boolean looksLikeTechnicalAnswer(String normalized) {
        int wordCount = normalized.split(" ").length;
        if (wordCount < 7) {
            return false;
        }
        int techHits = 0;
        for (String term : TECHNICAL_CONTEXT_TERMS) {
            if (normalized.contains(term)) {
                techHits++;
                if (techHits >= 2) {
                    return true;
                }
            }
        }
        return false;
    }
}
