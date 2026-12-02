package com.aiinterview.platform.common.util;

import org.springframework.web.util.HtmlUtils;

import java.util.regex.Pattern;

/**
 * Làm sạch văn bản do STAFF gửi lên trước khi ghi vào {@code job_descriptions}.
 *
 * <p>JD được nhập qua API nên không thể tin nội dung là chữ thuần: nếu FE không escape khi
 * hiển thị, một thẻ {@code <script>} nằm trong tiêu đề hay mô tả sẽ thành lỗ hổng stored XSS cho
 * mọi ứng viên đọc tin.</p>
 *
 * <p>Thứ tự xử lý là phần dễ sai nhất: bỏ thẻ rồi mới giải mã entity thì {@code &#60;img
 * src=x onerror=…&#62;} thoát ra thành thẻ thật. Vì vậy mỗi vòng lặp <b>giải mã entity trước</b>
 * rồi mới bỏ thẻ, và lặp tối đa {@value #MAX_PASSES} lần để dọn cả entity lồng nhau
 * ({@code &amp;lt;script&amp;gt;}). Sau vòng lặp, phần đuôi của thẻ không đóng (ví dụ
 * {@code <img src=x onerror=…} không có {@code >}) bị cắt bỏ.</p>
 *
 * <p><b>Đây chỉ là phòng thủ best-effort phía server.</b> Không có bộ lọc chuỗi nào đúng cho mọi
 * ngữ cảnh HTML, nên FE vẫn phải render nội dung JD dạng text (không gán vào {@code innerHTML}),
 * coi mọi giá trị trả về như chuỗi đã escape.</p>
 */
public final class JobTextSanitizer {

    /** Số vòng giải mã + bỏ thẻ; đủ cho các payload entity lồng nhau mà không lặp vô hạn. */
    private static final int MAX_PASSES = 3;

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
        String text = value;
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            // Giải mã trước: &lt;script&gt; là thẻ thật sau khi giải mã, phải bị bỏ ở chính vòng này.
            String legacy = HtmlUtils.htmlUnescape(text);
            String stripped = stripOnce(legacy);
            // So với chính đầu vào của vòng: vòng chỉ giải mã mà không bỏ được gì thì chuỗi vẫn đã
            // đổi, phải lặp tiếp để dọn payload mã hoá hai lần (&amp;lt;script&amp;gt;).
            if (stripped.equals(text)) {
                break;
            }
            text = stripped;
        }
        // Thẻ không đóng không lọt vào TAG (thiếu '>') nên phải cắt riêng, nếu không nó nằm lại
        // nguyên trong JD và chỉ chờ FE render sai là thành XSS.
        text = dropUnclosedTag(text);
        text = text.replace('\u00a0', ' ');
        text = INLINE_SPACES.matcher(text).replaceAll(" ");
        text = SPACES_AROUND_NEWLINE.matcher(text).replaceAll("\n");
        text = REPEATED_NEWLINES.matcher(text).replaceAll("\n\n");
        return text.trim();
    }

    /** Một lượt: bỏ khối script/style, đổi thẻ còn lại thành xuống dòng. */
    private static String stripOnce(String value) {
        String withoutScripts = STYLE_BLOCK.matcher(SCRIPT_BLOCK.matcher(value).replaceAll(" ")).replaceAll(" ");
        return TAG.matcher(withoutScripts).replaceAll("\n");
    }

    /**
     * Bỏ dấu {@code <} còn sốt lại của thẻ không đóng. Chỉ xoá ký tự mở thẻ, giữ nguyên phần chữ
     * phía sau: {@code <img src=x onerror=1} thành chữ vô hại và {@code a<b} không bị mất đuôi.
     */
    private static String dropUnclosedTag(String value) {
        StringBuilder cleaned = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            char next = i + 1 < value.length() ? value.charAt(i + 1) : 0;
            boolean opensTag = current == '<'
                    && (Character.isLetter(next) || next == '/' || next == '!');
            if (!opensTag) {
                cleaned.append(current);
            }
        }
        return cleaned.toString();
    }
}
