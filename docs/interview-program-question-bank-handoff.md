# Interview program ↔ ngân hàng câu hỏi — bàn giao cho dev

Tài liệu ngắn cho người dựng/tái dựng luồng interview: bank trả **cái gì**, trả **thế nào**, và
interview phải gọi đúng chỗ nào. Toàn bộ mô tả dưới đây khớp với code trên `dev`
(`QuestionBankServiceImpl`, `InterviewSeedServiceImpl`).

## 0. Ba điều phải biết trước

1. **Bank = DB**, không phải cache: `question_set` + `question` trong MySQL. Thiếu bộ thì sinh rồi ghi thẳng, lần sau đọc lại từ DB.
2. **Interview không nhận bản copy**: `acquireForInterview` trả **câu gốc** (còn `id`, còn `set`); buổi phỏng vấn tự lưu snapshot text (`interview_session.questions`).
3. **Đừng tự gọi AI** trong luồng interview: AI chỉ chạy bên trong bank khi cell hoàn toàn trống. Sau khi có bộ, mọi lượt sau đều 0 call AI.

## 1. Bề mặt API (`QuestionBankService`)

| Method | Dùng cho | Trả về | Ghi DB | Gọi AI |
|---|---|---|---|---|
| `acquire(position, skill, difficulty, type, language, needed, userId)` | study — cấp câu tự động, ưu tiên xoay vòng bộ | `AcquireResult` (**bản copy**) | `user_set_usage`, `question_set.times_used`, sinh bộ nếu thiếu | Có, khi cell còn chỗ |
| `acquireFromStudy(..., setId, userId)` | study — user chọn đúng 1 bộ | `AcquireResult` (copy) | `user_set_usage` | Không |
| **`acquireForInterview(skill, difficulty, language, needed)`** | **interview** | `InterviewAcquisition` (**câu gốc**) | Chỉ khi sinh bộ mới; **không** ghi usage | Có, chỉ khi cell chưa có bộ dùng được |
| `createSetForUser(..., subtopicKey, focus, userId)` | màn "user tạo bộ" | `QuestionSet` | `question_set`, `question` | Có |

Ghi chú: `position` có trong chữ ký nhưng **không được dùng** (bộ câu khoá theo `skill + difficulty`, không gắn vị trí — D14). Interview luôn đi với `QuestionType.ESSAY`.

## 2. Kiểu trả về

```java
record AcquireResult(List<Question> questions, int requested, Long setId)        // study
record InterviewAcquisition(List<Question> questions, int requested, List<Long> setIds) // interview
```

| Field | Ý nghĩa |
|---|---|
| `questions` | Danh sách câu — **cố định, không sửa được** (đã `List.copyOf`) |
| `requested` | Số câu caller xin (`needed`) — chỉ để log/đối chiếu |
| `served()` | `questions.size()` — **luôn tính từ list**, không nhận từ ngoài |
| `setId` / `setIds` | Bộ nguồn (interview: 0 hoặc 1 phần tử; study: bộ cấp nhiều câu nhất đứng đầu) |

**`served != requested` là bình thường**: cell đạt trần 8 bộ, cạn câu, hoặc bộ ngắn → trả ít hơn.
Riêng interview, `served` **có thể lớn hơn** `requested` vì bank trả nguyên bộ, caller mới cắt (mục 5).

## 3. Câu trả về là gì

**Interview — câu gốc trong bank**

| Field | Giá trị |
|---|---|
| `id` | Có — dùng để dedupe giữa các bộ |
| `set` | Lazy proxy → **chỉ gọi `getSet().getId()`** trong transaction; ra ngoài transaction lấy `theme` sẽ nổ (open-in-view đã tắt) |
| `topic` | `null` |
| `archetype` | Có thể `null` với câu cũ → planner hạ về `DEFINITION` |
| `reviewStatus = REJECTED` | **Không bao giờ** được trả (`findBySetIdAndReviewStatusNot`) |

**Study — bản copy chưa persist**: `topic = null`, `set = null`, `contentKey/fingerprint/cacheKey = null`,
`poolQuestionId` = id câu gốc, `timesUsed = 0`. Caller gán `topic` rồi `saveAll`; câu gốc trong bank không đổi.

## 4. `acquireForInterview` chạy thế nào

```
skillTag + difficulty + language + needed
        │
        ├─ 0. needed <= 0 ─────────────────────────────► empty(needed)
        ├─ 1. SkillKeys.normalize(skill) ; language null → "en"
        ├─ 2. preferredInterviewSet(cell = skill|difficulty|ESSAY|language)
        │       ├─ nhóm scope=INTERVIEW (id asc) → bộ đầu tiên CÒN CÂU
        │       └─ không có → mọi bộ của cell → bộ đầu tiên CÒN CÂU
        ├─ 3. set == null && canGrowCell ? (auto-create && usableSetCount < 8)
        │       └─ generateInterviewSet(scope=INTERVIEW,
        │             size = clamp(max(needed, 10), 1..20))
        │             unique collision → dùng lại bộ request khác vừa tạo
        ├─ 4. questions = servableQuestions(setId)   // TOÀN BỘ bộ, không cắt needed
        └─ 5. KHÔNG markServed, KHÔNG ghi user_set_usage
              → InterviewAcquisition(questions, needed, [setId]?)
```

Hệ quả cần nhớ:

- Cell chỉ có **1 bộ STUDY** 10 câu → interview dùng luôn 10 câu đó (không sinh trùng, không copy).
- Muốn buổi phỏng vấn "riêng" hơn: admin tạo bộ `scope = INTERVIEW` cho cell đó; khi có, nhóm INTERVIEW luôn được chọn trước.
- Bank **không** cắt theo `needed`, **không** loại câu user đã làm: hai việc đó thuộc interview (mục 5).
- Bank không đụng cooldown/xoay vòng của study → interview không làm lệch thứ tự bộ study của user.

## 5. Dây chuyền interview đã có (dùng làm mẫu)

`POST /api/v1/mock-interviews/prepare` → `InterviewSeedService.prepare` → `POST /api/v1/mock-interviews` (mode `AVATAR` + `style`) dùng lại seeds.

1. `jobRepository.findByIdAndDeletedAtIsNull(jobId)` → 404 nếu không có.
2. `resolveSkills(job)`: `job.requiredSkills` split `[,;|]` → `SkillKeys.normalize` → dedupe; rỗng thì match `job.position` với `position_catalog` (exact title/slug trước, rồi contains). Rỗng cả hai → **400**.
3. `skillCount = min(planner.skillCount(total), skills.size())` với `skillCount = ceil(total/5)` clamp 1..4; `skillQuotas` chia đều, **phần dư dồn về skill đầu** (cùng JD → cùng quota).
4. `difficulty = planner.difficultyOf(experienceLevel, title)`: intern/fresher/junior → `BEGINNER`; senior/lead/principal/manager → `ADVANCED`; còn lại `INTERMEDIATE`.
5. `language`: request → `interview.question-language`; `style` null → `BALANCED`.
6. Lặp từng skill: `acquireForInterview(skill, difficulty, language, quota[i])` → gom câu, **dedupe theo `question.getId()`**, gom `setIds`.
7. `planner.trim(pool, planner.archetypeQuota(total, style))`: quota theo trọng số style (largest remainder), lượt 1 lấy đúng quota, lượt 2 bù bằng câu còn lại → buổi vẫn đủ câu.
8. Pool rỗng → **400**; không thì trả `{jobId, jobTitle, position, style, difficulty, requested, served, questions[{skillName, skillKey, questionText, archetype, questionId, setId}]}`.

Trong `MockInterviewServiceImpl.start`: seeds chỉ sinh khi mode `AVATAR` **và** có `style`; nếu bank/AI lỗi → log warn, trả list rỗng, phiên vẫn mở và avatar tự sinh câu. Seeds được chốt thành `QuizQuestion.text` (snapshot) — buổi phỏng vấn **không** giữ entity `Question`.

## 6. Nên / không nên khi tự dựng luồng interview

**Nên**

- Chỉ gọi `acquireForInterview`; cắt số câu + chọn archetype do phía interview quyết.
- Dedupe theo `question.getId()` trước khi trim.
- Chốt snapshot text/DTO ngay trong request; không mang entity ra ngoài transaction.
- Chấp nhận `served < requested` (buổi ngắn hơn) thay vì bịa thêm câu.
- Nếu interview chỉ là phần phụ của luồng khác: bọc `try/catch`, lỗi bank không chặn luồng chính.

**Không nên**

- Dùng `acquire()` cho interview: trả bản copy, ghi `user_set_usage`, đụng cooldown study.
- Gọi `createSetForUser`/AI trong lúc bắt đầu phỏng vấn: bank đã tự sinh khi cell trống.
- Đọc `question.getSet().getTheme()` ngoài transaction (lazy, open-in-view off).
- Sửa/xoá câu gốc hay ghi `user_set_usage` bằng tay.
- Kỳ vọng bank trả đúng `needed` câu, hoặc trả câu chưa từng được ai làm.

## 7. Cấu hình & kiểm thử

| Key | Ảnh hưởng interview |
|---|---|
| `interview.question-language` | Ngôn ngữ mặc định của cell khi request không gửi `language` |
| `study.question-set.auto-create` | `false` ⇒ cell trống thì trả rỗng, **không sinh bộ** |
| `study.question-set.max-sets-per-cell` | Trần 8 bộ/cell — chạm trần thì không sinh thêm |
| `study.question-set.target-size` (10) / `max-target-size` (20) | Kích thước bộ interview được sinh: `clamp(max(needed,10), 1..20)` |

Test tham chiếu: `InterviewSeedServiceImplTest`, `InterviewQuestionPlannerTest`, `QuestionBankServiceImplTest`.
Log để soi: `interview cell=.../... set=... generated=... served=.../...` và `interview prepare user=... job=... seeds=.../...`.

## 8. Đọc thêm

- `docs/question-bank-flow.md` — toàn cảnh bank (schema, luồng study, admin, bất biến).
- `docs/superpowers/specs/2026-11-24-question-set-bank-design.md` §12 — hợp đồng interview.
- `docs/api-inventory.csv` — route `POST /mock-interviews/prepare`, `POST /mock-interviews`.
