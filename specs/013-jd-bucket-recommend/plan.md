# Implementation Plan: Gợi ý JD theo NEED HAVE / GOOD TO HAVE (v2)

**Date**: 2026-12-01 | **Spec**: [spec.md](./spec.md) | **Trạng thái**: sẵn sàng Phase 2
**Base**: `PositionRecommendationService` (so catalog ↔ CV), `JobDescription`, `SkillMatcher`/`SkillKeys`,
`LevelRank`, `AdminJobImportController` (TopCV/ITviec, ADMIN-only), `AdminPositionController`.

## Summary

Thay luồng "so vị trí seed" bằng luồng "so JD thật": STAFF nhập JD kèm 2 bộ kỹ năng (NEED HAVE /
GOOD TO HAVE) + vị trí/level từ dropdown; hệ thống chấm điểm có trọng số 3/1, tự tách CHUNG/RIÊNG
**lúc đọc** bằng phép giao set (không lưu DB), định danh JD bằng `goodToHaveKey` (rỗng ⇒ `NOTHING`).
Không lọc theo NEED HAVE hay level, chỉ xếp hạng. `/positions/*` giữ nguyên, đánh dấu deprecated.

## Quyết định thi công

| Việc | Cách làm | Lý do |
|---|---|---|
| Lưu kỹ năng | 1 dòng/JD, 2 cột JSON (`need_have`, `good_to_have`) | STAFF nhập theo bộ; không bùng nổ dòng; 1 query nạp cả catalog |
| Mapping JSON | `AttributeConverter<List<SkillRef>, String>` + cột `TEXT` | `ddl-auto: validate` không lệch kiểu như `json` native; không thêm dependency |
| CHUNG | `Map<groupKey, Set<String>>` dựng mỗi request bằng `retainAll` | Luôn đúng khi JD đổi; 0 timer, 0 cột phụ |
| So khớp | `LinkedHashSet<String>` cho CV và cho từng bộ JD, chấm bằng `contains` | O(k) thay vì O(k×m) so chuỗi |
| Nguồn vị trí/level | `position_catalog` (id, name) + danh sách level cố định `LevelRank` | Tránh `position` chuỗi tự do |
| Dữ liệu cũ | JD chưa có `jd_skill_set` ⇒ fallback `requiredSkills` = NEED HAVE | Không chặn demo khi DB còn JD seed |

## Lô A — Schema + tầng đọc/ghi bộ kỹ năng  (commit `feat(jd): luu bo ky nang JD (need have / good to have)`)

1. `V14__jd_skill_set.sql` — 2 phần:
   a. `ALTER TABLE job_descriptions ADD COLUMN position_catalog_id BIGINT NULL` + FK `position_catalog(id)`
      (vị trí là thuộc tính của JD; cột `position` chuỗi giữ nguyên cho FE cũ).
   b. `CREATE TABLE jd_skill_set`: `id`, `jd_id BIGINT NOT NULL UNIQUE`, `need_have TEXT NOT NULL`,
      `good_to_have TEXT NULL`, `updated_at DATETIME NOT NULL`, FK `job_descriptions(id)` cascade,
      index `uk_jd_skill_set_jd`.
2. `model/entity/JdSkillSet.java` + `model/dto/JdSkillRef` (`key`, `name`) + `common/util/JdSkillCodec`
   (JSON qua Jackson, null-safe, `[]` khi rỗng, giải mã hỏng trả danh sách rỗng thay vì làm sập request).
   Dùng codec ở tầng service thay vì attribute converter để kiểm soát được dữ liệu cũ.
3. `model/repository/JdSkillSetRepository` (`findByJobId`, `findByJobIdIn`).
4. `service/job/JdSkillSetService`: `save(jobId, needHave[], goodToHave[])` (chuẩn hoá key, dedupe,
   một kỹ năng chỉ thuộc một bộ, NEED HAVE ≥ 1), `resolve(jobId)` / `resolveAll(jobIds)` (trả bộ kỹ năng
   theo jdId, fallback `requiredSkills` cho JD cũ + log WARN đếm số JD fallback).

## Lô B — API cho STAFF: nhập JD + dropdown vị trí  (commit `feat(admin): API STAFF tao JD kem bo ky nang`)

5. `model/dto/request/AdminJdRequest`: `title`, `companyName`, `positionId`, `level` (enum từ `LevelRank`),
   `needHave[]`, `goodToHave[]`, `description`, `requirements`, `status`.
6. `controller/admin/AdminJdController`: `POST /api/v1/admin/jds`, `PUT /api/v1/admin/jds/{id}`,
   `@PreAuthorize("hasAnyRole('STAFF','ADMIN')")`; ghi `job_descriptions` + `jd_skill_set` trong 1 transaction.
   `status` mặc định `OPEN` (không qua duyệt như import hiện tại), cho phép gửi để STAFF tự chọn;
   `employer` = STAFF đang đăng nhập (tiền lệ `TopCvImportServiceImpl`).
7. `GET /api/v1/positions/options?q=&limit=` trong `PositionController` (JWT): đọc `position_catalog`
   đang active, trả `{positionId, name, key, level}` của từng dòng + `availableLevels[]` một lần ở cấp
   response; `q` rỗng ⇒ alphabet.
8. Mở quyền import: `AdminJobImportController` đổi `hasRole('ADMIN')` → `hasAnyRole('STAFF','ADMIN')`;
   rà `JwtSecurityConfig`/`SecurityConfig` để rule `/api/v1/admin/**` không chặn STAFF (chỉ nới cho
   `/api/v1/admin/jds/**` và `/api/v1/admin/jobs/import/**`).

## Lô C — Chấm điểm + 2 endpoint gợi ý  (commit `feat(jd): goi y JD theo need have va good to have`)

9. `service/job/JdMatchService` (`recommend`, `match`):
   - nạp 1 lần: CV (`cvKeys` + `targetLevel`), JD `OPEN` + `jd_skill_set` (join fetch, ≤ `max-jds` 200);
   - CV rỗng ⇒ ném `BadRequestException("Hãy Scan CV trước")`;
   - dựng `groupKey = positionKey + "|" + level` (fallback position, rồi `"_"`), `common = ⋂ needHave`;
   - chấm `score = 100 × (3·matchedNeed + 1·matchedGood) / (3·needCount + 1·goodCount)`, `score = null`
     khi `needCount = 0`;
   - `goodToHaveKey` sắp xếp nối `|`, rỗng ⇒ `NOTHING`; `groupId = goodToHaveKey + "@" + positionKey`;
   - sort `score ↓ → (needCount+goodCount) ↓ → |levelGap| ↑ → title ↑ → jobId ↑`; `group=true` giữ JD
     điểm cao nhất mỗi `groupId`; cắt `limit` **sau** khi nhóm.
10. `model/dto/response/JdRecommendationResponse` + `JdBuckets` (matched/missing/count cho 3 bucket).
11. `controller/job/JdRecommendationController`: `GET /api/v1/jd-recommendations`,
    `GET /api/v1/jd-recommendations/{jobId}` (`@PreAuthorize("isAuthenticated()")`), `limit` 1..50.
12. `application.yml`: `app.jd-match.weights.need-have=3`, `good-to-have=1`, `app.jd-match.max-jds=200`.
13. Đánh dấu `@Deprecated` + log INFO ở `PositionController.recommendations` và `matchPosition`.

## Lô D — Test + docs  (commit `test(jd): ...` và `docs: ...`)

14. `JdSkillSetServiceImplTest`: chuẩn hoá/dedupe, trùng giữa 2 bộ, NEED HAVE rỗng ⇒ lỗi, fallback `requiredSkills`.
15. `JdMatchServiceImplTest`: CHUNG = giao 100%; nhóm < 2 JD ⇒ toàn bộ RIÊNG; trọng số 3/1; `score = null`
    xếp cuối; `NOTHING`; `group=true` gộp theo `goodToHaveKey@position`; sort tất định; CV rỗng ⇒ 400.
16. `JdRecommendationControllerTest` (offline `TestRunner`): 401/404/limit clamp, JD `DRAFT` ⇒ 404.
17. Đăng ký class test mới vào `scripts/testcheck/run-extra-tests.ps1`.
18. Docs: `docs/api-inventory.csv` +4 dòng (jd-recommendations, {jobId}, positions/options, admin/jds);
    `spec/known-gaps.md` bullet 013; ghi chú deprecate `/positions/recommendations`.

## Rủi ro / né

- **`position_catalog` chỉ có vài dòng seed** ⇒ dropdown nghèo; Lô B đọc catalog nên cần STAFF/Admin
  thêm vị trí trước (đã có `AdminPositionController`). Nếu trống thì `positionId` cho phép null ở MVP.
- **`position` của JD import TopCV là chuỗi tự do** ⇒ khi STAFF bổ sung bộ kỹ năng phải chọn `positionId`;
  JD chưa gán `positionId` ⇒ `groupKey = "_"`, toàn bộ NEED HAVE là RIÊNG (đúng luật, không crash).
- **JD cũ chưa có bộ kỹ năng** ⇒ fallback `requiredSkills`, log WARN để đo mức độ thiếu dữ liệu.
- **Nới quyền STAFF** ⇒ chỉ mở đúng 2 nhóm URL, có test 403 cho role `ROLE_USER`.

## Kiểm chứng

- `scripts/testcheck/rebuild-main.ps1` + `run-extra-tests.ps1` (154 → ~175 test).
- Thủ công: STAFF tạo 2 JD cùng vị trí+level (1 có GOOD TO HAVE, 1 rỗng) → candidate có CV gọi
  `/jd-recommendations` thấy `NOTHING`, `groupKey`, CHUNG tách đúng; xoá 1 JD khỏi nhóm ⇒ CHUNG đổi ngay.
