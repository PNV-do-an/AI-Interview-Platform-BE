package com.aiinterview.platform.model.enums;

/** Lifecycle of one JD moderation record (spec 004 FR-003). */
public enum ModerationAction {
    SUBMITTED,
    RESUBMITTED,
    /** Employer pulled the JD back out of the review queue before anyone decided. */
    WITHDRAWN,
    APPROVED,
    REJECTED,
    /**
     * STAFF/ADMIN tự đăng trực tiếp, không qua hàng chờ duyệt.
     *
     * <p>Tách khỏi {@link #APPROVED} để thống kê duyệt/từ chối không bị đội lên bởi những JD chưa
     * từng nằm trong hàng chờ: {@code APPROVED} chỉ còn nghĩa "người kiểm duyệt đã bấm duyệt".</p>
     */
    PUBLISHED
}
