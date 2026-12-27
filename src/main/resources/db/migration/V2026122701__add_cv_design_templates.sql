-- Version is above existing date-based migrations so already-deployed databases apply it without out-of-order mode.
INSERT IGNORE INTO cv_templates (id, name, description, layout_key, active, sort_order, created_at, updated_at)
VALUES
    ('editorial', 'Editorial', 'Phong cách tạp chí với tiêu đề nổi bật và điểm nhấn đỏ gạch', 'editorial', TRUE, 40, NOW(6), NOW(6)),
    ('sidebar', 'Sidebar', 'Bố cục hai cột với cột thông tin xanh đậm', 'sidebar', TRUE, 50, NOW(6), NOW(6)),
    ('executive', 'Executive', 'Trang nhã, chuyên nghiệp với điểm nhấn vàng đồng', 'executive', TRUE, 60, NOW(6), NOW(6));
