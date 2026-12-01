-- V14: vị trí chuẩn cho JD + bộ kỹ năng NEED HAVE / GOOD TO HAVE do STAFF nhập.
--
-- position_catalog_id cho phép gom JD theo vị trí chuẩn (slug) để tính phần NEED HAVE "chung"
-- giữa các JD cùng vị trí + level. Cột nullable vì JD cũ (import TopCV) chưa gán vị trí chuẩn.
ALTER TABLE job_descriptions
    ADD COLUMN position_catalog_id BIGINT NULL;

ALTER TABLE job_descriptions
    ADD CONSTRAINT fk_job_descriptions_position_catalog
        FOREIGN KEY (position_catalog_id) REFERENCES position_catalog (id);

-- Mỗi JD đúng một dòng: hai bộ kỹ năng lưu dạng JSON array [{"key":"java","name":"Java"}].
-- good_to_have rỗng ([]) chính là trường hợp "JD không có yêu cầu đặc biệt" (NOTHING).
-- Phần NEED HAVE "chung" KHÔNG lưu ở đây: nó được tính lại lúc đọc bằng phép giao các bộ NEED HAVE
-- của các JD cùng nhóm, nên luôn đúng khi có JD mới được duyệt/đóng.
-- Chạy lại được trên DB đã có bảng (môi trường dev từng chạy tay V14): IF NOT EXISTS để không
-- làm hỏng Flyway khi migration bị đánh dấu lỗi giữa đường.
CREATE TABLE IF NOT EXISTS jd_skill_set (
    id           BIGINT   NOT NULL AUTO_INCREMENT PRIMARY KEY,
    jd_id        BIGINT   NOT NULL,
    need_have    TEXT     NOT NULL,
    good_to_have TEXT     NULL,
    updated_at   DATETIME NOT NULL,
    UNIQUE KEY uk_jd_skill_set_jd (jd_id),
    CONSTRAINT fk_jd_skill_set_job
        FOREIGN KEY (jd_id) REFERENCES job_descriptions (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
