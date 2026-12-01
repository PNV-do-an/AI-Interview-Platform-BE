package com.aiinterview.platform.common.util;

import org.springframework.web.util.HtmlUtils;

import java.util.regex.Pattern;

/**
 * Làm sạch văn bản do STAFF gửi lên trước khi ghi vào {@code job_descriptions}.
 *
 * <p>JD được nhập qua API nên không thể tin nội dung là chữ thuần: nếu FE không escape khi
 * hiển thị, một thẻ {@code <script>} nằm trong tiêu đề hay mô tả sẽ thành lỗ hổng stored XSS cho
 * mọi ứng viên đọc tin. Cách xử lý giữ đúng tinh thần bộ bóc tách của luồng cào JD TopCV/ITviec
 * ({@code TopCvImportServiceImpl.stripHtml}): bỏ hẳn khối script/style, đổi thẻ còn lại thành
 * xuống dòng, giải mã entity HTML rồi gộp khoảng trắng thừa — tức là giữ nội dung đọc được, chỉ
 * loại phần nguy hiểm.</p>
 */
public final class JobTextSanitizer {

    /** Khối script/style bị bỏ cả nội dung, không chỉ bỏ thẻ. */
    private static final Pattern SCRIPT_BLOCK = Pattern.compile("(?is)<script.*?</script>");
    private static final Pattern STYLE_BLOCK = Pattern.compile("(?is)<style.*?</style>");

    /** Mỗi thẻ còn lại được coi như một dấu ngắt dòng để mô tả nhiều đoạn không dính thành một câu. */
    private static final Pattern TAG = Pattern.compile("<[^>]+>", Pattern.DOTALL);

    private static final Pattern INLINE_SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern SPACES_AROUND_NEWLINE = Pattern.compile(" *\\n *");
    private static final Pattern REPEATED_NEWLINES = Pattern.compile("\\n{3,}");

    private JobTextSanitizer() {
    }

    /**
     * Trả về văn bản đã bỏ thẻ HTML và chuẩn hóa khoảng trắng; {@code null} giữ nguyên {@code null}
     * để cột nullable không bị biến thành chuỗi rỗng.
     */
    public static String stripTags(String value) {
        if (value == null) {
            return null;
        }
        String withoutScripts = STYLE_BLOCK.matcher(SCRIPT_BLOCK.matcher(value).replaceAll(" ")).replaceAll(" ");
        String text = TAG.matcher(withoutScripts).replaceAll("\n");
        // Giải mã sau khi bỏ thẻ: &lt;b&gt; là chữ người dùng gõ, không phải thẻ cần bỏ.
        text = HtmlUtils.htmlUnescape(text);
        text = text.replace('\u00a0', ' ');
        text = INLINE_SPACES.matcher(text).replaceAll(" ");
        text = SPACES_AROUND_NEWLINE.matcher(text).replaceAll("\n");
        text = REPEATED_NEWLINES.matcher(text).replaceAll("\n\n");
        return text.trim();
    }
}
