# Plan tiếp theo — sửa lỗi study program sau phase 1

Spec nguồn: `docs/superpowers/specs/2026-11-24-question-set-bank-design.md`
Plan phase 1: `docs/superpowers/plans/2026-11-24-question-set-bank-implementation.md` (phase 1–8)
Hành vi as-built: `docs/question-bank-flow.md`
Điểm mở: `spec/known-gaps.md`

Tài liệu này **thay cho phần "việc còn lại" của plan 2026-11-24** kể từ 2026-11-27. Lý do tách file:
plan cũ còn pending change trong IDE nên chưa gộp được; nội dung dưới đây đã đối chiếu code thật.

## 1. Phase 1 đã đi qua những gì

| Phase | Commit | Trạng thái | Lệch so với plan ban đầu |
|---|---|---|---|
| 1 — schema + entity + repository | `1532201`, `4c65198` | xong | thêm `V13__baseline_schema.sql` cho DB trắng; chuỗi thật V1..V13, `baseline-version: 10` |
| 2 — `content_key` chống trùng nghĩa | `5954655` | xong | — |
| 3 — prompt + `QuestionSetService` | `447e635` | xong | — |
| 4 — rotation + `acquire` | `deb15f1` | xong | sort bằng Java, không JPQL `CASE` |
| 5 — skill-options + generate | `d730218` | xong | `SkillOptionResponse` không có `matchScore` (giữ quyết định) |
| 6 — chấm điểm + summary | `651e468` | xong | cache đọc `JsonNode`, nhận cả snake_case |
| 7 — admin hậu kiểm | `5830836` | xong | đổi tên `QuestionPool*` → `QuestionBank*` |
| 8 — đóng gói | chưa commit | **dở** | đã sửa `api-inventory.csv`, `spec/known-gaps.md`, spec, `application.yml` (xoá `study.question-pool`); thêm `docs/question-bank-flow.md` |

Ngoài plan, đã xong: `user_cv.target_position_id` + `V11` (user chọn vị trí đích trước khi upload CV; migration đã guard `INFORMATION_SCHEMA` nên chạy được cả khi cột có sẵn).

Kiểm chứng 2026-11-27: `run-extra` 104, `run-core` 124, `run-security` 89, `run-auth` 104 → **421/421 xanh**.

## 2. Ranh giới `SkillMatcher` ↔ `SkillKeys` (vì sao hai hàm không còn liên quan)

| Hàm | Dùng ở | Chuẩn hoá | Không dùng cho |
|---|---|---|---|
| `SkillMatcher` | `PositionRecommendationServiceImpl` (CV → vị trí) | 50+ alias, bỏ hậu tố version, số nhiều → số ít, tách `HTML/CSS` | study program, question bank, admin |
| `SkillKeys` | skill-options, generate, acquire, `question.skill_key`, `question_set.skill_key`, subtopic, admin | lowercase, `-`/`_` → space, 9 alias, cắt 100 | so khớp CV ↔ `position_catalog` |

Hai hàm cố ý độc lập; điểm chạm duy nhất là `SkillOptionServiceImpl` (đọc `user_skill`).

Hệ quả phải biết trước khi sửa study:

1. `skill-options` dedupe bằng `SkillKeys` → "RESTful API" và "RESTful APIs" ra **2 dòng**; user chọn cả hai → 2 topic gần trùng + 2 call AI.
2. Cell phân mảnh: "java 17" ≠ "java", "html/css" ≠ "html"/"css" → `max-sets-per-cell`, coverage, subtopic đếm theo từng mảnh.
3. Không "vá" bằng cách gọi `SkillMatcher` trong study: đổi `skill_key` làm mất liên kết `question_set` / `question` / `skill_subtopic` cũ và `fingerprint` cũ (base có skillKey).

## 3. Bước tiếp theo

### 9.1 — Đóng phase 8

1. Commit phần docs đang dở (`api-inventory.csv`, `spec/known-gaps.md`, spec, plan, `docs/question-bank-flow.md`, `application.yml`).
2. Gộp tài liệu này vào plan 2026-11-24 khi IDE hết pending change.
3. Số test trong `docs/question-bank-flow.md` §14 đã đúng 421 — không cần sửa.

### 9.2 — Sửa lỗi study program (rẻ → đắt)

**9.2a. `skill-options` trả về 2 dòng gần giống nhau**

- Vấn đề: danh sách đang dedupe bằng `SkillKeys` (yếu) nên "RESTful API" và "RESTful APIs", "Java" và "Java 8" là 2 dòng riêng; user chọn cả hai → 2 topic, 2 call AI, nội dung gần trùng.
- Cách làm: gộp theo khoá mạnh (`SkillMatcher.normalize`) ở tầng **đọc**; `skillKey` trả về vẫn là `SkillKeys` nên không đổi danh tính cell, không cần migration; giữ tên hiển thị của dòng có proficiency cao hơn.
- Kiểm chứng: test "RESTful API" + "RESTful APIs" → 1 dòng.
- Giới hạn: chỉ chặn trùng **trong cùng một CV**. Hai user viết khác nhau vẫn tạo 2 cell — chỉ 9.2e mới xử lý được.

**9.2b. Cooldown chưa tồn tại**

- Vấn đề: `user_set_usage.available_at` chỉ được set `NULL` trong `markServed`, không nơi nào set tương lai. `select` sắp xếp "chưa nhận → `available_at` cũ nhất (NULL = 1970) → `times_used` → `id`", nên bộ vừa học xong lại được ưu tiên. `redo-after-days*`, `score-*-threshold` là config chết.
- Cách làm: trong `updateProgress`, khi topic đủ câu (`completed_questions == total_questions`) và `topic.set != null`: lấy `averageScoreByTopicAndSet(topicId, setId)` (repository **đã có sẵn**) → `null` = 4 ngày, `< 6` = 1 ngày, `6..8` = 4 ngày, `≥ 8` = 14 ngày → set `user_set_usage.available_at = now + days`.
- Phải chốt soft hay hard: `select` hiện chỉ **sắp thứ tự** theo `available_at`, không lọc, nên set còn hạn vẫn được dùng nếu các bộ khác không đủ câu. Đề xuất **soft** (giữ sắp thứ tự) + ẩn bộ còn hạn khỏi danh sách cho user chọn; chỉ hard-block nếu sau này có `redo` làm lối thoát.
- Kiểm chứng: 4 case trên + test rotation bỏ qua bộ chưa tới hạn.
- Rủi ro: cell chỉ có 1 bộ (hay gặp ở dev) → học xong là hết câu để học → cần 9.3 (redo bỏ qua cooldown) hoặc cho phép sinh bộ mới.

**9.2c. Config chết — đây là 2 con số khác nhau**

- `max-topics-per-program` = số **skill/topic trong 1 program**. Yml đang 10, code hardcode 5; nối config vô điều kiện sẽ gấp đôi số call AI mỗi request → đề xuất default 5.
- Số **set trong 1 chủ đề** do `sets-per-subtopic` (mặc định 1) + `max-sets-per-cell` (8) quyết định, **không** do số subtopic. Subtopic do admin khai (`PUT /admin/skills/{skillKey}/subtopics`); AI chỉ trả `concept` rồi map vào subtopic ADMIN còn slot, chưa có taxonomy thì tạo `AI_SUGGESTED` để admin promote/merge.
- `auto-generate-on-cv-upload` không ai đọc; implement sẽ gọi AI ngay khi upload CV, trái quyết định "user tự chọn skill" của phase 5 → đề xuất xoá key.

**9.2d. Topic không tự bù câu** — chốt "snapshot" (giữ hành vi hiện tại, ghi rõ vào flow doc) hoặc lazy top-up khi `total_questions` < yêu cầu.

**9.2e. Canonical key chung (chỉ khi chốt)**

- Vấn đề: cùng một skill đang có **2 khoá ở 2 bảng** — `position_required_skill.skill_key` ghi bằng `SkillMatcher` ("rest api"), còn `question_set.skill_key` / `question.skill_key` / `skill_subtopic.skill_key` ghi bằng `SkillKeys` ("restful apis").
- Cách làm: nâng `SkillKeys.normalize` lên luật mạnh (alias + số nhiều + bỏ version), `SkillMatcher` chỉ còn phần matching-only; thêm `V14` backfill 3 cột, xử lý va chạm unique `(skill_key, content_key)` / `(skill_key, subtopic_key)` và recompute `fingerprint`.
- Chốt kèm: version **bỏ khỏi key** ("java 17" → "java", version vẫn nằm trong `skill_name` và prompt); `HTML/CSS` **giữ 1 key** ("html/css") vì tách sẽ thành 2 topic.

(a) và (b) là lỗi người dùng thấy được; (c)–(e) là nợ kỹ thuật.

### 9.3 — Endpoint còn thiếu: `POST /study/sets/{setId}/redo`

- Vì sao cần: (1) sau khi có cooldown, user không thể học lại bộ vừa xong — cần lối thoát chủ động; (2) cell chỉ có 1 bộ thì rotation hết đường xoay, redo cho học lại đúng nội dung đó; (3) FE cần nút "làm lại bộ" — contract đã thiết kế ở spec §7.5.
- Khác rotation: redo đi theo `set_id` user chọn, **bỏ qua** cooldown, **không** gọi AI, chỉ tạo `study_topic` mới trong program hiện tại và copy câu như lượt cấp bình thường (câu đã trả lời vẫn được phép xuất hiện lại).
- Thứ tự: làm sau 9.2b vì redo phải ghi đè `available_at` mà cooldown vừa set.
- Kiểm chứng: `UserRedoSelfServiceTest` (đang gạch trong spec §13).

### 9.4 — Interview phase 2 (chỉ sau khi tách generator)

- Vì sao: `QuestionBankServiceImpl.createSet` hiện vừa chọn subtopic, vừa dựng bộ, vừa persist trong `TransactionTemplate` → muốn tái dùng cho interview phải copy nguyên đoạn; test cũng phải mock `save` của 3 repository.
- Cách làm: tách `QuestionSetGeneratorService` = phần "AI → `PendingSet`" (không persist), bank impl chỉ còn chọn + ghi. Interview sau đó dùng lại đúng phần chọn bộ (`INTERVIEW` trước, fallback `STUDY`, không sinh bộ) theo spec §12.
- Phạm vi: 9.4 **không** liên quan position recommendation — track CV → vị trí đã xong và tách riêng; 9.x chỉ giải quyết study program + question bank.

**Trạng thái 2026-11-30 — đã làm một phần, khác cách dự kiến**:

- **Không** tách `QuestionSetGeneratorService`: bank impl thêm `acquireForInterview` rồi gọi lại `createSet(...)` (thêm tham số
  `QuestionSetScope`), nên phần "chọn subtopic + persist" vẫn nằm trong `QuestionBankServiceImpl`. Chấp nhận vì chỉ còn **một**
  đường sinh bộ; tách thật vẫn là nợ kỹ thuật khi có nguồn sinh bộ thứ ba.
- Interview **được sinh bộ khi cell trống** (D15/D26 đổi cùng ngày, ngược với câu "không sinh bộ" ở bullet trên):
  `POST /api/v1/mock-interviews/prepare` → `InterviewSeedServiceImpl` → `InterviewQuestionPlanner`; docs: `question-bank-flow.md`
  §10 + §16.15/16.16, `api-inventory.csv` STT 167.
- Còn lại của 9.4: nối seed vào `MockInterviewServiceImpl` / `POST /ai/sessions` và viết `app/interview_prompt.py` (chưa làm).

## 4. Thứ tự commit

| # | Nội dung |
|---|---|
| 1 | docs + config phase 8 |
| 2 | 9.2a dedupe skill-options + test |
| 3 | 9.2b cooldown + test |
| 4 | 9.2c config thật + test |
| 5 | 9.3 redo endpoint + test |
| 6 | 9.4 tách generator (+ interview khi bắt đầu) |

## 5. Rủi ro

| Rủi ro | Xử lý |
|---|---|
| Đổi `SkillKeys` (9.2e) làm `skill_key` cũ không tra được | chỉ làm khi có nhu cầu thật; kèm migration backfill + recompute fingerprint trong cùng lần deploy |
| Cooldown dùng score trung bình của topic chưa đủ dữ liệu | mặc định 4 ngày khi chưa có answer; không chặn request, chỉ ảnh hưởng thứ tự rotation |
| `skill-options` gộp bằng `SkillMatcher` nhưng `acquire` vẫn dùng `SkillKeys` | chấp nhận: gộp chỉ ở mức hiển thị, không đổi danh tính cell |

## 6. Cần chốt trước khi code

| # | Câu hỏi | Đề xuất |
|---|---|---|
| 1 | Làm 9.2a (gộp hiển thị, không đụng DB) trước, hay làm luôn 9.2e (canonical key + V14 backfill)? | 9.2a trước; 9.2e khi có dữ liệu thật cần gộp cell |
| 2 | Version trong key: "java 17" → "java"? | Bỏ version khỏi key, giữ trong `skill_name` + prompt AI |
| 3 | `HTML/CSS` khi lên canonical key? | Giữ 1 key "html/css" (tách sẽ thành 2 topic) |
| 4 | `auto-generate-on-cv-upload` | Xoá key (giữ luồng user tự chọn skill) |
| 5 | `max-topics-per-program` | Đổi yml về 5, đọc bằng `@Value` |
| 6 | Topic thiếu câu (9.2d) | Giữ "snapshot" + ghi rõ trong flow doc |

## 7. Đã làm 2026-11-28 — màn "user chọn bộ" (chèn trước 9.2)

Chốt với user: (a) quota subtopic **đếm theo từng độ khó**; (b) `subtopicKey`/`focus` trong form tạo bộ là **optional**.
User là người chọn bộ (không phải hệ thống) nên phải có API danh sách + API tạo bộ.

| # | Việc | File |
|---|---|---|
| 1 | Quota `sets-per-subtopic` tính theo difficulty; user chọn subtopic thì khoá đúng subtopic đó, đủ quota → 400 | `QuestionSetRepository.countBySubtopicIdAndDifficulty`, `QuestionSetServiceImpl.subtopicsUnderQuota/requestedSubtopic` |
| 2 | `SetGenerationContext` nhận `requestedSubtopicKey` + `requestedTheme` (constructor cũ giữ nguyên) | `SetGenerationContext` |
| 3 | `acquireFromStudy` (cấp **cả bộ**, không gọi AI, bộ đã xong → học lại) và `createSetForUser` (sinh bộ theo form, vẫn chịu trần cell) | `QuestionBankService(Impl)` |
| 4 | `GET /study/subtopics`, `GET /study/question-sets`, `POST /study/question-sets` | `StudySetController`, `StudySetCatalogService(Impl)`, 4 DTO/enum mới |
| 5 | `POST /study/generate` nhận `setId` cho từng skill → cấp **cả bộ** user chọn (bỏ qua `questionsPerTopic`) | `GenerateProgramRequest`, `StudyProgramServiceImpl.createTopic` |
| 6 | 7 test mới + 5 test bổ sung; `run-extra` 116, tổng **433/433 xanh** | `StudySetCatalogServiceImplTest`, `QuestionBankServiceImplTest`, `QuestionSetServiceImplTest` |

Hệ quả lên các mục dưới:

- **9.3 (redo)**: đã có đường tương đương — `POST /study/generate` với `setId` cấp lại bộ đã xong. Endpoint riêng chỉ còn cần nếu muốn redo **không** tạo chương trình mới ⇒ hạ ưu tiên.
- **9.2b (cooldown)**: vẫn mở, nhưng `GET /study/question-sets` đã trả `availableAt` để FE hiện "còn X ngày".
- **9.2c**: phần quota đã xong; còn `max-topics-per-program` (yml 10 vs code 5) và `auto-generate-on-cv-upload`.
- **9.2a (dedupe skill-options)**: **chưa** làm — vẫn là việc kế tiếp rẻ nhất.
- **Server-side phòng tạo bộ trùng**: trần `max-sets-per-cell` + quota theo độ khó đã chặn; chưa có unique index theo `(subtopic, difficulty)` nên race 2 request đồng thời vẫn có thể tạo 2 bộ (chấp nhận, xử lý ở V14 nếu cần).