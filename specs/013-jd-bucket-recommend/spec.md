# Feature Specification: Gợi ý JD theo bucket NEED HAVE / GOOD TO HAVE

**Created**: 2026-12-01 · **Status**: Draft (chờ chốt Clarify) · **Input**: sơ đồ luồng
"JD catalog → Scan CV → Recommend suitable JD" (ảnh người dùng gửi 2026-12-01) + code
`PositionRecommendationService` hiện tại.

## Bối cảnh

Luồng đang code so khớp **vị trí trong catalog** (`position_catalog` + `position_required_skill`,
danh sách kỹ năng phẳng, mọi kỹ năng 1 điểm) với kỹ năng trong CV. Thiết kế ban đầu khác ở ba điểm:

1. Đơn vị so khớp là **JD thật của thị trường** (JD công ty A – Middle BE, JD công ty B – Senior BE…),
   catalog vị trí chỉ là từ điển chuẩn hoá.
2. Yêu cầu của mỗi JD được chia thành 3 nhóm có trọng số khác nhau:
   **NEED HAVE – CHUNG**, **NEED HAVE – RIÊNG**, **GOOD TO HAVE** (có thể có).
3. **GOOD TO HAVE là định danh của JD**: hai JD cùng NEED HAVE nhưng khác GOOD TO HAVE là hai JD
   khác nhau; JD không có yêu cầu đặc biệt ⇒ GOOD TO HAVE = `NOTHING`. Kết quả gợi ý được chọn/nhóm
   theo khoá này, không chỉ theo % khớp.

## User Stories

**US-01** Candidate đã Scan CV: hệ thống trả danh sách JD đang mở, xếp theo điểm có trọng số theo
bucket, mỗi JD nêu rõ kỹ năng đã đáp ứng / còn thiếu theo từng bucket.

**US-02** Candidate chọn một vị trí muốn ứng tuyển: xem được "vì sao JD này khớp" — bucket NEED HAVE
CHUNG đạt bao nhiêu, thiếu bao nhiêu, GOOD TO HAVE trùng gì.

**US-03** JD không có yêu cầu đặc biệt vẫn được gợi ý bình thường, định danh `goodToHaveKey = NOTHING`,
không bị coi là dữ liệu lỗi.

**US-04** Employer/admin tạo hoặc sửa JD: yêu cầu bucket được sinh lại tự động khi nội dung JD đổi,
không cần nhập tay từng dòng.

## Functional Requirements

- **FR-001** Bảng mới `jd_requirement(jd_id FK job_descriptions, bucket ENUM('NEED_HAVE_COMMON',
  'NEED_HAVE_SPECIFIC','GOOD_TO_HAVE'), skill_name, skill_key, weight INT NULL)`; unique
  `(jd_id, bucket, skill_key)`. Viết bằng migration `V14__jd_requirement.sql` (Flyway đang bật,
  `ddl-auto: validate` — không dựa vào ddl-auto).
- **FR-002** Sinh yêu cầu bucket từ dữ liệu sẵn có của JD, **tất định, không gọi AI**:
  `requiredSkills` (comma-string) là nguồn chính, so khớp bằng khóa đã chuẩn hoá
  (`SkillMatcher.normalize` — dùng lại phần normalize có sẵn, không tự viết lại).
  - **NEED HAVE – CHUNG** = kỹ năng xuất hiện ở **100% JD** trong cùng nhóm vị trí (JD có `position`
    chuẩn hoá bằng nhau). Không dùng ngưỡng phần trăm: 9/10 JD có kỹ năng đó thì nó vẫn là RIÊNG,
    vì còn 1 JD không yêu cầu.
  - **NEED HAVE – RIÊNG** = kỹ năng còn lại của chính JD đó.
  - **GOOD TO HAVE** = kỹ năng nằm trong câu chứa `ưu tiên / plus / nice to have / lợi thế` của
    `requirements` hoặc `description`.
  - Nhóm vị trí chỉ có **1 JD** thì không có mẫu số để coi là "chung" ⇒ toàn bộ NEED HAVE xếp RIÊNG.
    Một kỹ năng chỉ thuộc đúng một bucket, ưu tiên GOOD TO HAVE > CHUNG > RIÊNG khi trùng.
- **FR-003** Điểm khớp có trọng số: `score = 100 × Σweight(khớp) / Σweight(tất cả)`, trọng số mặc
  định CHUNG 3 / RIÊNG 2 / GOOD TO HAVE 1, đọc từ `app.jd-match.weights.*` (có default trong code).
  Kỹ năng trùng sau chuẩn hoá chỉ tính một lần, dùng `SkillMatcher` + `cvKeys` phía CV như hiện tại.
- **FR-004** **Không có cổng lọc nào.** NEED HAVE là bắt buộc nên đã được phản ánh bằng trọng số
  (3/2) chứ không cần thêm ngưỡng phần trăm: JD thiếu kỹ năng CHUNG vẫn được hiển thị, tự tụt
  xuống vì điểm thấp hơn. Response trả cờ `meetsAllNeedHave` (đủ 100% kỹ năng NEED HAVE) để FE gắn
  nhãn "chưa đủ yêu cầu bắt buộc".
- **FR-005** `goodToHaveKey` = các `skill_key` của nhóm GOOD TO HAVE sắp xếp tăng dần, nối `|`;
  rỗng ⇒ `NOTHING`. Trả trong response và dùng để nhóm/dedupe JD trùng định danh (giữ JD điểm cao
  nhất mỗi nhóm khi `group=true`).
- **FR-006** Endpoint mới (giữ nguyên `/positions/*` cũ):
  - `GET /api/v1/jd-recommendations?limit=&group=` → danh sách JD gợi ý.
  - `GET /api/v1/jd-recommendations/{jobId}` → chi tiết một JD.
- **FR-007** Chỉ xét JD `OPEN` và chưa xoá mềm; JD không có `requiredSkills` và chưa có bucket ⇒
  bỏ qua, không trả lỗi.
- **FR-008** Level **không dùng để lọc** — thực tế ít JD đang `OPEN` đúng level candidate muốn,
  nên JD lệch level vẫn hiển thị nhưng xếp sau. Thứ tự tất định: điểm có trọng số ↓ → `|levelGap|`
  ↑ (gần level hơn lên trước, null xuống cuối) → title ↑ → `goodToHaveKey` ↑.
- **FR-009** Sinh lại bucket khi `job_descriptions.requirements`/`requiredSkills`/`position` đổi
  (so `updatedAt` với mốc sinh gần nhất); thao tác này không chặn request đọc (sinh lazy khi đọc).
- **FR-010** Không tổ hợp input nào (jobId lạ, limit âm, JD chưa có kỹ năng) trả 500.

## Out of scope

- Voucher / luồng "Hiện voucher (5 cái)" và apply: feature khác.
- Thay đổi `/positions/recommendations`, `/positions/market`: giữ nguyên cho tới khi JD flow ổn định.
- AI trích xuất bucket từ JD text: để sau, hợp đồng `jd_requirement` không đổi.
- Job posting do employer nhập tay chọn bucket: chỉ sinh tự động (FR-002).

## Clarify (cần chốt trước khi code)

- **C-1** ~~Trọng số~~ **đã chốt 2026-12-01**: NEED HAVE CHUNG 3 / RIÊNG 2 / GOOD TO HAVE 1.
- **C-2** ~~Ngưỡng cổng NEED HAVE CHUNG~~ **đã bỏ 2026-12-01**: NEED HAVE đã là bắt buộc, thể hiện
  bằng trọng số; không thêm ngưỡng phần trăm. JD thiếu NEED HAVE vẫn hiển thị kèm cờ
  `meetsAllNeedHave=false`.
- **C-3** ~~Cách tách CHUNG/RIÊNG~~ **đã chốt 2026-12-01**: CHUNG = có trong 100% JD cùng nhóm vị trí,
  xác định bằng khóa chuẩn hoá sẵn có (`SkillMatcher.normalize`), không dùng ngưỡng 50%.
- **C-4** Có cần endpoint cho admin xem/sửa bucket của một JD không, hay chỉ đọc?

## Acceptance (tóm tắt)

1. JD có 3 nhóm kỹ năng; điểm tính theo trọng số, có test cho từng bucket và trường hợp trùng kỹ năng.
2. JD thiếu nhóm GOOD TO HAVE ⇒ `goodToHaveKey = NOTHING`, vẫn gợi ý.
3. JD thiếu NEED HAVE CHUNG vẫn xuất hiện trong list, có `meetsAllNeedHave = false` và xếp sau JD
   đủ điều kiện; JD lệch level vẫn hiển thị nhưng xếp sau JD gần level hơn.
4. Hai JD cùng NEED HAVE, khác GOOD TO HAVE ⇒ hai dòng riêng khi `group=false`.
5. Offline harness xanh; docs (`api-inventory.csv`, `spec/known-gaps.md`) cập nhật.
