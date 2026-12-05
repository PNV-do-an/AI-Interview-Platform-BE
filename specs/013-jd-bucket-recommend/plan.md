# Implementation Plan: Gợi ý JD theo bucket (013)

**Date**: 2026-12-01 | **Spec**: [spec.md](./spec.md) | **Trạng thái**: chờ chốt C-1..C-4
**Base**: `PositionRecommendationService` (so `position_catalog` với `user_skill`), `JobDescription`
(`requiredSkills` comma-string, `job_moderation_records`, `JobStatus.OPEN`), `SkillMatcher` +
`SkillMatcher.cvKeys`.

## Summary

Bổ sung một tầng mới song song, **không sửa** `/positions/*`: bảng `jd_requirement` chia yêu cầu của
từng JD theo 3 bucket, sinh tất định từ dữ liệu JD đang có, chấm điểm có trọng số, lấy
`goodToHaveKey` (rỗng = `NOTHING`) làm định danh. Kết quả tất định, không gọi AI, không tốn token.

## Current-state → đích

| Thiết kế | Hiện có | Việc phải làm |
|---|---|---|
| Đơn vị so khớp = JD thật | `job_descriptions` chỉ để hiển thị/duyệt | Đọc JD `OPEN` trong luồng mới; catalog giữ nguyên |
| 3 bucket NEED HAVE CHUNG / RIÊNG / GOOD TO HAVE | `position_required_skill` phẳng 1 bucket | Bảng `jd_requirement` + enum bucket + `weight` |
| Trọng số khác nhau theo bucket | mỗi kỹ năng 1 điểm | `score = Σweight(khớp)/Σweight(tổng)` |
| Định danh cuối bằng GOOD TO HAVE | không có | `goodToHaveKey` + sentinel `NOTHING`, dedupe theo nhóm |
| Scan CV → skill + experience | có `user_cv`/`user_skill`, chưa có experience số | dùng skill; `user_cv.target_level` cho `levelGap` (đã có ở 012) |

## Technical Context

- Flyway đang bật, `ddl-auto: validate`, `baseline-version: 10` ⇒ **bắt buộc** migration
  `V14__jd_requirement.sql`; không thêm cột bằng ddl-auto. Enum trong migration khớp entity
  (`@Enumerated(EnumType.STRING)` + `@Column(columnDefinition = ...)` không cần — Hibernate validate
  chỉ so kiểu cột, dùng `VARCHAR(32)` cho `bucket` nhưng khai `@Enumerated(STRING)` là đủ).
- Tái dùng: `SkillMatcher.normalize/keys/cvKeys/matches`, `LevelRank`, `UserCvRepository`,
  `UserSkillRepository` — không viết lại logic so khớp.
- JD nguồn: `JobDescriptionRepository` (cần query `status = OPEN and deleted_at is null` kèm
  `requiredSkills`, `position`, `experienceLevel`, `updatedAt`).
- Cấu hình: `app.jd-match.weights.need-have-common|need-have-specific|good-to-have` (3/2/1),
  `app.jd-match.max-jds` (200) để chặn quét vô hạn. Không có ngưỡng cổng NEED HAVE.

## Lô A — Schema + sinh bucket

1. `model/enums/JdRequirementBucket.java` (`NEED_HAVE_COMMON`, `NEED_HAVE_SPECIFIC`, `GOOD_TO_HAVE`).
2. `model/entity/JdRequirement.java` (FK `job_id` → `job_descriptions`, `bucket`, `skill_name`,
   `skill_key`, `weight`, `generated_at`); repository `JdRequirementRepository`
   (`findByJobId`, `deleteByJobId`, `existsByJobId`).
3. `V14__jd_requirement.sql`: bảng + unique `(job_id, bucket, skill_key)` + index `(job_id)`;
   `ON DELETE CASCADE` theo JD.
4. `service/job/JdRequirementClassifier` (tất định, dùng lại `SkillMatcher.normalize`):
   - đọc `requiredSkills` → danh sách key (dedupe theo key chuẩn hoá);
   - **CHUNG**: key có mặt trong **100% JD cùng nhóm vị trí** (`SkillMatcher.normalize(position)`
     bằng nhau); không dùng ngưỡng phần trăm — thiếu 1 JD là đã thành RIÊNG;
   - **RIÊNG**: các key còn lại của `requiredSkills`; nhóm chỉ có 1 JD ⇒ toàn bộ NEED HAVE là RIÊNG;
   - **GOOD TO HAVE**: key xuất hiện trong câu chứa `ưu tiên|plus|nice to have|lợi thế` của
     `requirements`/`description` (regex, không phân biệt hoa thường);
   - một key chỉ thuộc đúng một bucket, ưu tiên GOOD TO HAVE > CHUNG > RIÊNG khi trùng.
5. `service/job/JdRequirementService.ensureFor(jobId)`: sinh lazy khi đọc, ghi lại nếu
   `job.updatedAt` mới hơn `max(generated_at)`.

## Lô B — Chấm điểm + endpoint

6. `service/job/JdMatchService`:
   - `recommend(userId, limit, group)` và `match(userId, jobId)`;
   - nạp CV một lần (`CvProfile` giống 012: `skillKeys` + `targetLevel`), nạp JD + requirements một lần;
   - điểm theo bucket, `levelGap` qua `LevelRank.gap`;
   - **không lọc** theo NEED HAVE hay theo level: JD thiếu bắt buộc/lệch level vẫn hiển thị, chỉ
     tự tụt hạng; cờ `meetsAllNeedHave` cho FE gắn nhãn;
   - `group=true`: giữ JD điểm cao nhất cho mỗi `goodToHaveKey`;
   - sort: `score` ↓ → `|levelGap|` ↑ (null cuối) → `title` ↑ → `goodToHaveKey` ↑.
7. `model/dto/response/JdRecommendationResponse.java`: `jobId`, `title`, `companyName`, `position`,
   `level`, `targetLevel`, `levelGap`, `score`, `meetsAllNeedHave`, `goodToHaveKey`, `buckets` (mỗi
   bucket: `matched`/`missing`/`matchedWeight`/`totalWeight`/`percentage`).
8. `controller/job/JdRecommendationController` — `GET /api/v1/jd-recommendations`,
   `GET /api/v1/jd-recommendations/{jobId}` (auth, limit chặn 1..50, mặc định 10).
9. `application.yml`: thêm `app.jd-match.*`; `docker-compose.yml` không cần forward (giá trị mặc định).

## Lô C — Test + docs

10. `JdRequirementClassifierTest`: CHUNG chỉ khi 100% JD cùng vị trí có kỹ năng (3 JD có Java +
    1 JD thiếu Java ⇒ Java thành RIÊNG của 3 JD đó); nhóm 1 JD ⇒ toàn bộ RIÊNG; GOOD TO HAVE theo
    cụm "ưu tiên"; kỹ năng trùng tên khác dấu; JD không có GOOD TO HAVE.
11. `JdMatchServiceImplTest`: điểm có trọng số (CHUNG 3 > GOOD 1); JD thiếu NEED HAVE vẫn có trong
    list với `meetsAllNeedHave=false` và xếp sau; JD lệch level vẫn hiển thị nhưng xếp sau;
    `goodToHaveKey = NOTHING`; hai JD khác GOOD TO HAVE là hai dòng; `group=true` còn một dòng;
    sort tất định khi trùng điểm.
12. Đăng ký 2 class test vào `scripts/testcheck/run-extra-tests.ps1` (nguồn + test).
13. Docs: `docs/api-inventory.csv` thêm 2 dòng 169–170; `spec/known-gaps.md` thêm bullet 013
    (rule tất định, chưa AI, chưa voucher); `docs/question-bank-flow.md` không đổi.

## Rủi ro / cách né

- **N+1**: nạp JD + requirements bằng 1 query `join fetch` (open-in-view = false).
- **Quét toàn bảng JD**: giới hạn `max-jds` và chỉ `OPEN`, log khi chạm trần.
- **Sinh bucket ghi trong request đọc**: gói trong transaction riêng, lỗi sinh ⇒ log + bỏ qua JD
  đó, không làm hỏng response.
- **Đổi `requiredSkills` sau khi đã sinh**: so `updatedAt` (FR-009); không có job scheduler.

## Kiểm chứng

- `rebuild-main.ps1` + `run-extra-tests.ps1` (154 → ~170 test).
- Thủ công (sau khi chốt Clarify): `GET /api/v1/jd-recommendations` với 2 JD seed có/không GOOD TO HAVE;
  kiểm `goodToHaveKey` và thứ tự ổn định giữa 2 lần gọi.
