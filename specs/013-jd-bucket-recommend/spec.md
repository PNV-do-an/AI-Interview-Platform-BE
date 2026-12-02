# Feature Specification: Gợi ý JD theo NEED HAVE / GOOD TO HAVE (v2)

**Created**: 2026-12-01 · **Status**: Draft v2 (đã sửa theo trao đổi 2026-12-01) · **Input**: sơ đồ
"JD catalog → Scan CV → Recommend suitable JD" + chốt của người dùng về mô hình lưu trữ và luồng nhập JD.

## Bối cảnh

Luồng cũ so **vị trí seed** (`position_catalog` + `position_required_skill`, danh sách kỹ năng phẳng,
mỗi kỹ năng 1 điểm) với kỹ năng trong CV. Thiết kế đúng phải so **JD thật** (`job_descriptions` đang
`OPEN`) với CV, với yêu cầu của JD do **STAFF nhập thành 2 phần**:

- **NEED HAVE** — bắt buộc. Hệ thống tự tách tiếp thành CHUNG / RIÊNG.
- **GOOD TO HAVE** — có thể có (nice to have); rỗng nghĩa là JD "không có yêu cầu đặc biệt".

`NEED HAVE – CHUNG` không phải dữ liệu nhập tay mà là **kỹ năng có mặt ở 100% JD cùng nhóm vị trí**,
dùng để không phải so lại phần chung cho từng JD. Nó **không được lưu vào DB**, tính lại mỗi lần đọc.

## Quyết định đã chốt

| # | Quyết định |
|---|---|
| D-1 | Lưu 1 dòng/JD: `jd_skill_set(jd_id UNIQUE, need_have JSON, good_to_have JSON)`; `good_to_have = []` chính là `NOTHING` |
| D-2 | CHUNG tính lúc đọc bằng phép giao set trên NEED HAVE của các JD cùng nhóm; không có bảng/cột/timer |
| D-3 | Nhóm = `positionKey + level`; nếu nhóm < 2 JD thì bỏ level (chỉ `positionKey`); vẫn < 2 thì toàn bộ NEED HAVE là RIÊNG. `positionKey` lấy từ `position_catalog.slug`; JD chưa gán vị trí chuẩn ⇒ `"_"`, không fallback chuỗi `position` tự do; JD chưa có `jd_skill_set` (fallback `requiredSkills`) không tham gia phép giao CHUNG |
| D-4 | Trọng số: NEED HAVE (chung = riêng) **3**, GOOD TO HAVE **1**, cấu hình `app.jd-match.weights.*` |
| D-5 | Không lọc theo NEED HAVE, không lọc theo level — chỉ xếp hạng |
| D-6 | CV chưa có kỹ năng ⇒ `400 "Hãy Scan CV trước"` (khác luồng cũ trả `200 + []`, có chủ đích) |
| D-7 | `/positions/recommendations` + `/{id}/match` deprecated; `/positions/market` giữ |
| D-8 | STAFF nhập JD qua API mới `POST/PUT /api/v1/admin/jds`; import TopCV/ITviec mở thêm cho STAFF |
| D-9 | Vị trí + level nhập bằng **dropdown** từ danh mục chuẩn (`GET /api/v1/positions/options`) |
| D-10 | `job_descriptions.position_catalog_id BIGINT NULL` là liên kết tới danh mục (vị trí là thuộc tính của JD); cột `position` (chuỗi) giữ nguyên cho FE cũ |
| D-11 | JD do STAFF tạo có `status = OPEN` ngay (giống import hiện tại), không qua vòng duyệt; **chỉ ADMIN** được gửi `status` khác `OPEN`, STAFF gửi lên sẽ nhận `403`; STAFF chỉ sửa JD do chính mình đăng (JD của người khác trả `404`), ADMIN sửa mọi JD; `employer` = STAFF đang đăng nhập (tiền lệ `TopCvImportServiceImpl`) |

## User Stories

**US-01** Candidate đã Scan CV nhận danh sách JD `OPEN` xếp theo độ khớp có trọng số, mỗi JD nêu rõ
kỹ năng bắt buộc còn thiếu và kỹ năng "có thể có" đã trùng.

**US-02** JD không có yêu cầu đặc biệt (`good_to_have = []`) vẫn được gợi ý, định danh `NOTHING`.

**US-03** Bật `group=true` để danh sách đa dạng theo định danh `goodToHaveKey + position`.

**US-04** JD thiếu NEED HAVE hoặc lệch level vẫn hiển thị kèm cờ cảnh báo, chỉ tụt hạng.

**US-05** STAFF tạo/sửa JD với 2 bộ kỹ năng, vị trí và level chọn từ danh mục.

**US-06** STAFF cào JD từ TopCV/ITviec rồi bổ sung 2 bộ kỹ năng cho JD đó.

## Functional Requirements

- **FR-001** Migration `V14__jd_skill_set.sql`: bảng `jd_skill_set(id, jd_id UNIQUE FK
  job_descriptions ON DELETE CASCADE, need_have JSON, good_to_have JSON, updated_at)`; không sửa
  `job_descriptions`/`position_required_skill` (Flyway bật, `ddl-auto: validate`).
- **FR-002** Mỗi phần tử kỹ năng là cặp `{key, name}`: `key = SkillMatcher.normalize(name)`, dedupe
  theo key trong từng bộ; tên hiển thị giữ nguyên cách STAFF nhập, trùng key thì lấy tên đầu tiên.
- **FR-003** `need_have` **bắt buộc ≥ 1** khi STAFF tạo/sửa JD (validate ở request). `good_to_have`
  được rỗng. Kỹ năng nằm trong cả 2 bộ ⇒ chỉ giữ ở `good_to_have` (một kỹ năng chỉ thuộc một bộ).
- **FR-004** CHUNG: nhóm JD `OPEN`, chưa xoá mềm, có `jd_skill_set`, theo `positionKey + level`
  (fallback `positionKey`, rồi fallback "không nhóm"); `common = ⋂ need_have` của nhóm.
  RIÊNG = `need_have − common`.
- **FR-005** Điểm: `score = 100 × (3×matchedNeedHave + 1×matchedGoodToHave) /
  (3×needHaveCount + 1×goodToHaveCount)`; `meetsAllNeedHave = (missingNeedHave == 0)`; JD có
  `need_have` rỗng (dữ liệu cũ chưa bổ sung) ⇒ `score = null`, xếp cuối, không 500.
- **FR-006** `goodToHaveKey` = key của GOOD TO HAVE sắp xếp tăng dần nối `|`, rỗng ⇒ `NOTHING`.
  Khoá nhóm khi `group=true` = `goodToHaveKey + "@" + positionKey` (JD `NOTHING` vẫn hiện theo vị trí).
- **FR-007** Sort tất định: `score` ↓ (null cuối) → `needHaveCount + goodToHaveCount` ↓ → `|levelGap|` ↑
  → `title` ↑ → `jobId` ↑.
- **FR-008** `GET /api/v1/jd-recommendations?limit=&group=` (JWT): CV chưa có kỹ năng ⇒ `400
  "Hãy Scan CV trước"`; `limit` mặc định 10, chặn 1..50; cắt **sau** khi nhóm.
- **FR-009** `GET /api/v1/jd-recommendations/{jobId}` (JWT): chi tiết 1 JD công khai; JD không tồn tại
  /không `OPEN`/xoá mềm ⇒ `404` cùng một message.
- **FR-010** `GET /api/v1/positions/options?q=&limit=` (JWT): trả `{positionId, name, key, level}` của
  từng dòng `position_catalog` (catalog chỉ có **một** `level` mỗi dòng) + `availableLevels[]` một lần ở
  cấp response (intern…principal) để FE dựng dropdown; `q` rỗng trả mặc định theo alphabet.
- **FR-011** `POST /api/v1/admin/jds` + `PUT /api/v1/admin/jds/{id}` (STAFF/ADMIN): tạo/sửa JD kèm
  `positionId`, `level`, `needHave[]`, `goodToHave[]`; ghi `position_catalog_id` và ghi/ghi đè
  `jd_skill_set` trong cùng transaction. `status` mặc định `OPEN`; chỉ ADMIN được gửi
  `status` khác `OPEN`, STAFF gửi lên nhận `403`;
  `employer` = STAFF đang đăng nhập.
- **FR-012** Import TopCV/ITviec: mở cho STAFF (hiện chỉ ADMIN); JD import chưa có `jd_skill_set`
  ⇒ cảnh báo trong response để STAFF bổ sung, không tự đoán bucket.
- **FR-013** JD chưa có `jd_skill_set` mà có `requiredSkills` (dữ liệu cũ): tạm coi toàn bộ
  `requiredSkills` là NEED HAVE, GOOD TO HAVE rỗng; log WARN đếm số JD rơi vào nhánh này.
- **FR-014** `/positions/recommendations` và `/positions/{id}/match` đánh dấu `@Deprecated` (giữ hành
  vi cũ), log INFO khi có request để đo lưu lượng chuyển đổi.
- **FR-015** Không tổ hợp input nào (limit âm, jobId lạ, JD 0 kỹ năng, trùng kỹ năng sau chuẩn hoá)
  trả 500.

## Response chính

`JdRecommendationResponse`: `jobId`, `title`, `companyName`, `position`, `level`, `targetLevel`,
`levelGap`, `score`, `meetsAllNeedHave`, `goodToHaveKey`, `groupId`, `needHaveCount`,
`goodToHaveCount`, `buckets{needHaveCommon, needHaveSpecific, goodToHave}` — mỗi bucket có
`matched[]`, `missing[]`, `matchedCount`, `totalCount`.

## Out of scope

- Voucher / apply; AI trích bucket từ JD text; admin sửa bucket trực tiếp trên bảng con.
- Xoá `/positions/*` (chỉ deprecate); bỏ `position_catalog`/`position_required_skill`.
- Cache kết quả gợi ý (chưa cần ở ≤ 200 JD).

## Acceptance (tóm tắt)

1. STAFF tạo JD bằng 2 bộ kỹ năng + dropdown vị trí/level; `need_have` rỗng ⇒ 400.
2. CHUNG đúng theo phép giao 100%, không lưu DB, đúng ngay khi thêm/đóng 1 JD trong nhóm.
3. Trọng số 3/1, `score = null` cho JD thiếu dữ liệu, xếp cuối.
4. `NOTHING` vẫn hiện; `group=true` gộp theo `goodToHaveKey + position`.
5. CV rỗng ⇒ 400; JD chưa công khai ⇒ 404; sort tất định giữa 2 lần gọi.
