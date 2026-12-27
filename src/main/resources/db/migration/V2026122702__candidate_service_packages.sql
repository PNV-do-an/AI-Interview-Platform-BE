-- Remove recruiter-only limit column from service packages.
ALTER TABLE service_packages DROP COLUMN job_post_limit;

-- Convert the old recruiter package seeds in place so existing orders keep their FK.
UPDATE service_packages
SET name = 'Gói 1 – Free',
    description = 'Thu hút người dùng · Dành cho người mới trải nghiệm',
    price = 0,
    duration_days = 30
WHERE name = 'Cơ bản';

UPDATE service_packages
SET name = 'Gói 2 – Pro',
    description = 'Gói chủ lực · Gói trả trước dành cho sinh viên',
    price = 99000,
    duration_days = 30
WHERE name = 'Chuyên nghiệp';

UPDATE service_packages
SET name = 'Gói 3 – Premium',
    description = 'Cao cấp · Dành cho người chuẩn bị ứng tuyển',
    price = 299000,
    duration_days = 60
WHERE name = 'Doanh nghiệp';

-- Replace the old recruiter features with candidate package features.
DELETE FROM service_package_features
WHERE package_id IN (
    SELECT id FROM service_packages
    WHERE name IN ('Gói 1 – Free', 'Gói 2 – Pro', 'Gói 3 – Premium')
);

INSERT INTO service_package_features (package_id, feature, idx)
SELECT id, '1 lượt phỏng vấn AI miễn phí', 0 FROM service_packages WHERE name = 'Gói 1 – Free'
UNION ALL
SELECT id, 'Chỉ sử dụng câu hỏi dễ', 1 FROM service_packages WHERE name = 'Gói 1 – Free'
UNION ALL
SELECT id, 'Báo cáo kết quả cơ bản', 2 FROM service_packages WHERE name = 'Gói 1 – Free'
UNION ALL
SELECT id, 'Xem danh sách mentor', 3 FROM service_packages WHERE name = 'Gói 1 – Free'
UNION ALL
SELECT id, 'Không bao gồm đặt lịch mentor miễn phí', 4 FROM service_packages WHERE name = 'Gói 1 – Free'
UNION ALL
SELECT id, '10 lượt phỏng vấn AI', 0 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, 'Câu hỏi dễ, trung bình và khó', 1 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, 'Báo cáo phân tích chi tiết', 2 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, 'Lưu lịch sử phỏng vấn', 3 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, 'Gợi ý cải thiện câu trả lời', 4 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, 'Hạn sử dụng 30 ngày', 5 FROM service_packages WHERE name = 'Gói 2 – Pro'
UNION ALL
SELECT id, '30 lượt phỏng vấn AI', 0 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Toàn bộ cấp độ câu hỏi', 1 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Báo cáo phân tích chuyên sâu', 2 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Lưu lịch sử và theo dõi tiến độ', 3 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Ưu tiên mở khóa bộ câu hỏi chuyên ngành', 4 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Ưu đãi đặt lịch mentor tối đa 5%', 5 FROM service_packages WHERE name = 'Gói 3 – Premium'
UNION ALL
SELECT id, 'Hạn sử dụng 60 ngày', 6 FROM service_packages WHERE name = 'Gói 3 – Premium';
