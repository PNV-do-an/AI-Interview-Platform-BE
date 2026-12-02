package com.aiinterview.platform.common.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Hành vi mong đợi của {@link JobTextSanitizer} sau review vòng 2 (finding S1).
 *
 * <p>Điểm mấu chốt: giải mã entity phải chạy <b>trước</b> khi bỏ thẻ, nếu không payload
 * {@code &#60;img onerror=…&#62;} chỉ bị đổi thành thẻ thật sau khi đã qua bước lọc. Thẻ không có
 * dấu đóng cũng bị cắt vì regex thẻ không bắt được chúng.</p>
 *
 * <p>Đây là phòng thủ best-effort phía server: mọi kết quả dưới đây chỉ nói "không còn chuỗi giống
 * thẻ", FE vẫn phải render nội dung dạng text.</p>
 *
 * <p>Mỗi test chia 3 khối comment: <b>Arrange</b> → <b>Act</b> → <b>Assert</b>.</p>
 */
class JobTextSanitizerTest {

    @Test
    @DisplayName("Entity number thoát ra thành thẻ img phải bị bỏ, không để lại thẻ thật")
    void dropsImageTagHiddenBehindNumericEntities() {
        // Arrange: payload dùng entity số để né bước lọc thẻ chạy trước khi giải mã
        String payload = "&#60;img src=x onerror=alert(1)&#62;";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert: không còn '<' của thẻ, không còn tên thuộc tính onerror
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Entity lt/gt bọc script phải bị bỏ cả nội dung script")
    void dropsScriptBlockHiddenBehindNamedEntities() {
        // Arrange: chuỗi an toàn khi nhìn thô nhưng trình duyệt lại hiểu là <script>
        String payload = "&lt;script&gt;alert(1)&lt;/script&gt;";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert: khối script bị xoá cả thân, không chỉ bỏ thẻ
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Payload mã hoá hai lớp vẫn bị dọn nhờ vòng lặp giải mã + bỏ thẻ")
    void dropsScriptBlockEncodedTwice() {
        // Arrange: &amp;lt; giải mã một lần ra &lt; — phải lặp tiếp mới thành thẻ để bỏ
        String payload = "&amp;lt;script&amp;gt;alert(1)&amp;lt;/script&amp;gt;";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("Thẻ lồng trong tên thẻ (<scr<script>ipt>) không để lại mảnh thẻ nào")
    void dropsTagOpenedInsideAnotherTag() {
        // Arrange: kỹ thuật chèn thẻ vào giữa tên thẻ để lách bộ lọc một lượt
        String payload = "<scr<script>ipt>";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert: không còn dấu '<' nào — phần chữ vụn còn lại (nếu có) là text thuần, không phải thẻ
        assertThat(result).doesNotContain("<").doesNotContain("script>");
    }

    @Test
    @DisplayName("Thẻ không có dấu đóng chỉ bị bỏ dấu '<', phần chữ vẫn còn")
    void cutsBracketOfUnclosedTagButKeepsText() {
        // Arrange: thiếu '>' nên regex thẻ không khớp
        String payload = "<img src=x onerror=1";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert: không còn '<' để trình duyệt dựng thẻ, phần nội dung không bị xoá oan
        assertThat(result).doesNotContain("<").contains("img src=x onerror=1");
    }

    @Test
    @DisplayName("Dấu nhỏ hơn đứng sát chữ chỉ mất ký tự '<', không mất đuôi câu")
    void keepsTailWhenLessThanIsFollowedByLetter() {
        // Arrange: "a<b" là văn bản thường, "R&D <Dev" là thẻ mở nhưng không có '>'
        // Act
        String compact = JobTextSanitizer.stripTags("a<b");
        String sentence = JobTextSanitizer.stripTags("R&D <Dev");

        // Assert: đuôi câu được giữ, chỉ ký tự mở thẻ bị loại
        assertThat(compact).isEqualTo("ab");
        assertThat(sentence).isEqualTo("R&D Dev");
    }

    @Test
    @DisplayName("Văn bản thường có C#, C++ và dấu nhỏ hơn được giữ nguyên")
    void keepsPlainTextWithSharpAndLessThanComparison() {
        // Arrange: '<' đứng trước khoảng trắng là toán tử, không phải mở thẻ
        String text = "C# / C++ / a < b";

        // Act
        String result = JobTextSanitizer.stripTags(text);

        // Assert
        assertThat(result).isEqualTo(text);
    }

    @Test
    @DisplayName("Thẻ định dạng bị đổi thành xuống dòng nhưng nội dung đọc được vẫn còn")
    void keepsReadableContentWhenOnlyFormattingTagsAreUsed() {
        // Arrange
        String payload = "<p>Mô tả <b>JD</b></p>";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert: mỗi thẻ là một dấu ngắt dòng, khoảng trắng thừa bị gộp
        assertThat(result).isEqualTo("Mô tả\nJD");
    }

    @Test
    @DisplayName("Khoảng trắng thừa và NBSP được gộp về một dấu cách")
    void collapsesWhitespaceAndNonBreakingSpace() {
        // Arrange
        String payload = "  Java \u00a0  Developer  ";

        // Act
        String result = JobTextSanitizer.stripTags(payload);

        // Assert
        assertThat(result).isEqualTo("Java Developer");
    }

    @Test
    @DisplayName("null giữ nguyên null để cột nullable không thành chuỗi rỗng")
    void keepsNullAsNull() {
        // Arrange + Act
        String result = JobTextSanitizer.stripTags(null);

        // Assert
        assertThat(result).isNull();
    }
}
