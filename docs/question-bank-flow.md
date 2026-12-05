# Ngân hàng câu hỏi & chương trình ôn tập — cách hoạt động

Tài liệu này mô tả **hành vi đang có trong code** (2026-11-27), không phải thiết kế mong muốn.
Thiết kế + lý do chọn: `docs/superpowers/specs/2026-11-24-question-set-bank-design.md`.
Kế hoạch từng phase: `docs/superpowers/plans/2026-11-24-question-set-bank-implementation.md`.
Danh sách route + body mẫu: `docs/api-inventory.csv`. Điểm còn mở: `spec/known-gaps.md`.

## 0. Đọc nhanh

- "Ngân hàng" là **DB thật** (`question_set` + `question`), không có Redis, không có cache.
- User **không bao giờ nhận câu gốc**: mỗi lượt cấp câu sinh ra một *bản copy* gắn vào `study_topic`.
  Nhờ vậy một câu dùng được cho nhiều user mà không sửa gì trên row gốc.
- AI chỉ được gọi khi **cell còn chỗ** (`times_used`/số bộ chưa đạt trần) và vẫn thiếu câu.
- Chấm điểm: `MCQ` chấm local (10/0), `ESSAY` gọi AI trả rubric; kết quả chấm lưu JSON vào `study_answer.ai_evaluation`.
- Interview (mock) nối vào bank ở 2 điểm: `POST /mock-interviews/prepare` trả câu nền và `POST /mock-interviews`
  (AVATAR + `style`) trả luôn bộ câu đó trong `questions` + ghi vào phiên (mục 10 + 16.15 + 16.17). Không gửi `style`
  thì phiên vẫn do AI service sinh câu như cũ.

## 1. Bản đồ thành phần

| Việc | Class | Ghi chú |
|---                                       |---                                   |---|
| Đọc skill từ CV để user chọn level       | `SkillOptionServiceImpl`             | chỉ đọc `user_skill`, không gọi AI |
| Tạo chương trình, nộp bài, đọc lại       | `StudyProgramServiceImpl` (573 dòng) | điều phối; gọi bank + AI + summary |
| Cấp câu (chọn + bù)                      | `QuestionBankServiceImpl`            | lớp truy cập bank, không cache |
| Chọn bộ/câu theo user + cooldown dữ liệu | `QuestionSetRotationServiceImpl`     | sort bằng Java, không JPQL `CASE` |
| Dựng bộ mới từ kết quả AI (chưa persist) | `QuestionSetServiceImpl`             | quota, subtopic, set_name, content_key |
| Prompt + parse JSON của AI               | `AIQuestionServiceImpl`              | sinh bộ, chấm ESSAY, nhận xét tổng |
| Nhận xét tổng 2 tầng + cache             | `ProgramSummaryServiceImpl`          | stats từ DB, AI có điều kiện |
| Hậu kiểm admin                           | `QuestionSetAdminServiceImpl`        | duyệt câu, coverage, duplicates, subtopic |
| HTTP                                     | `StudyProgramController`, `QuestionSetAdminController`, `SkillSubtopicAdminController` | route ở mục 12 |

## 2. Từ vựng

| Khái niệm | Nghĩa chính xác trong code |
|---|---|
| **Cell** | bộ 4 khóa `(skill_key, difficulty, question_type, language)`. Một cell chứa nhiều bộ. |
| **Set** (`question_set`) | một bộ câu cùng `theme`. Có `skill_key` + `difficulty` + `question_type` + `language` + `subtopic_id` + `archetype_quota`. |
| **Question gốc** | row trong `question` có `set_id != null`, `topic_id = null`. Đây là "tài sản" của bank; có `content_key`, `fingerprint`, `review_status`. |
| **Bản copy** | row do `copyForAssignment()` tạo: `topic_id != null`, `set_id = NULL`, `content_key/fingerprint/cache_key = NULL`, `pool_question_id` trỏ về câu gốc. Đây là câu user thực sự làm. |
| **Subtopic** (`skill_subtopic`) | nhãn con của skill (`networking`, `volumes`...). `source = ADMIN` (do người khai) hoặc `AI_SUGGESTED`. |
| **Archetype** | dạng câu: `DEFINITION, COMPARISON, APPLICATION, DEBUGGING, TRADE_OFF, SCENARIO`. |
| **Theme** | bối cảnh chung của bộ ("local dev setup", "CI pipeline") — AI trả, dùng làm phần sau tên topic. |
| **Usage** (`user_set_usage`) | user này đã nhận bộ nào, mấy lần, lúc nào, khi nào được cấp lại. |
| **Program / Topic / Answer** | `study_program` → nhiều `study_topic` (mỗi skill 1 topic) → `study_answer` (mỗi câu 1 dòng, cập nhật lần trả lời cuối). |

## 3. Dữ liệu

`V14__question_set_bank.sql` tạo/cập nhật các bảng dưới đây. Flyway đang **bật** (`baseline-version: 10`), Hibernate để `ddl-auto: validate`
— lệch entity với DB là app fail ngay lúc boot.

| Bảng | Cột mới/thêm quan trọng |
|---|---|
| `question_set` | `set_name` (UNIQUE, 120) · `scope` STUDY/INTERVIEW · `skill_key/skill_name/difficulty/question_type/language` · `theme` NOT NULL · `subtopic_id` NOT NULL · `archetype_quota` JSON · `times_used` · `created_by` (NULL = hệ thống sinh) |
| `question` | `set_id` · `archetype` · `content_key` · `review_status` (mặc định `AUTO_APPROVED`) · `pool_question_id` · `times_used` |
| `study_topic` | `set_id` — chỉ để truy vết; rotation đọc `user_set_usage` |
| `study_program` | `ai_summary` (JSON cache) · `ai_summary_at` |
| `study_answer` | `pool_question_id` · `attempt_count` · `ai_evaluation` (JSON) · `graded_at` |
| `user_set_usage` | UNIQUE `(user_id, set_id)` · `use_count` · `last_used_at` · `available_at` |
| `skill_subtopic` | UNIQUE `(skill_key, subtopic_key)` · `name` · `source` · `status` · `sort_order` |

Ràng buộc quyết định nhiều hành vi:

- `UNIQUE (skill_key, content_key)` trên `question`: cùng nội dung (sau chuẩn hoá) chỉ tồn tại **một lần trong một skill**,
  bất kể thuộc bộ nào. Bản copy có `content_key = NULL` nên không vướng (MySQL cho nhiều NULL).
- `UNIQUE (fingerprint)` toàn cục: hàng rào thứ hai chống trùng khi AI trả lại đúng câu cũ.
- `UNIQUE (set_name)`: hai request đua nhau vẫn không tạo được hai bộ cùng tên.

## 4. Luồng A — user tạo chương trình ôn tập

```
GET /study/skill-options            → danh sách skill từ CV (recommended 3 dòng đầu)
POST /study/generate {skills[]}     → program + mỗi skill 1 topic + câu đã copy
```

**Bước 1 — skill-options** (`SkillOptionServiceImpl`)

1. Lấy CV mới nhất của user (`findTopByUserIdOrderByUpdatedAtDesc`); chưa có CV → mảng rỗng (FE cho nhập tay).
2. Dedupe theo `SkillKeys.normalize(skillName)`, giữ dòng `proficiency` cao hơn.
3. Sort tên A→Z (cố ý **không** có điểm "phù hợp").
4. Cắt còn `study.skill-options-limit` (8 dòng), 3 dòng đầu `recommended = true`.
5. `suggestedDifficulty` suy từ proficiency: `BEGINNER→BEGINNER`, `ADVANCED/EXPERT→ADVANCED`, còn lại `INTERMEDIATE`.

**Bước 2 — generate** (`StudyProgramServiceImpl.generateProgram`)

1. Bắt buộc có CV, nếu không → 400 "Chưa có CV…".
2. Xác định `position` theo thứ tự: `request.targetPosition` → `cv.targetPosition` → `cv.suggestedPositions[0]` → 400.
3. Chuẩn hoá `skills`: rỗng/không hợp lệ sau normalize → 400; **> 5 skill → 400**; trùng key thì gộp và giữ difficulty cao hơn
   (so `ordinal`); mặc định `INTERMEDIATE`.
4. `questionsPerTopic` = request hoặc `study.questions-per-topic` (10), kẹp 1..50.
5. Ghi **program shell** trong một TX ngắn: title `Ôn tập - {position}`, `difficultyLevel = MIXED`, `status = ACTIVE`, `totalTopics = 0`.
6. Với từng skill: gọi `questionBankService.acquire(...)` **ngoài TX** → ghi `study_topic` + gán `topic_id` cho bản copy trong TX thứ hai
   (hai mốc TX là chủ đích: gọi AI vài chục giây không được giữ connection).
7. `totalTopics = số skill`; trả `StudyProgramResponse`.

Ghi chú hành vi:

- Topic title = `"{skillName} · {theme}"` nếu bộ có theme, không thì chỉ tên skill.
- `topic.totalQuestions = served` — có thể **nhỏ hơn** yêu cầu (cell đạt trần, câu bị REJECTED); khi đó log warn,
  admin bù bằng API thêm câu (lượt cấp sau mới thấy câu mới, topic đã tạo **không** tự dài ra).
- `programType` lấy từ request (`STUDY` mặc định). `INTERVIEW` có trong enum và DB; chỉ `POST /mock-interviews/prepare`
  sinh bộ với scope này (mục 16.15) — phiên avatar đọc lại đúng bộ đó khi start có `style` (mục 16.17).

## 5. Luồng B — cấp câu (`QuestionBankService.acquire`)

Đây là trái tim của hệ thống. Chữ ký:

```java
acquire(String position, String skillTag, DifficultyLevel difficulty,
        QuestionType type, String language, int needed, Long userId)
```

`position` **không dùng** bên trong (bộ câu không gắn position); giữ lại cho interview sau này.

```
skillKey = SkillKeys.normalize(skillTag)      // "NodeJS"/"Node.js" → cùng cell
language = lower(trim(language)) | "en"

1. rotation.select(skillKey, difficulty, type, language, needed, userId)
2. nếu picked < needed và cell còn chỗ → topUp()  (sinh 1 bộ rồi bù)
3. rotation.markServed(userId, servedSetIds)
4. mỗi câu gốc → copyForAssignment()  (chưa persist, caller gán topic rồi saveAll)
5. trả AcquireResult(questions, requested, firstSetId)
```

**Bước 1 — chọn bộ** (`QuestionSetRotationServiceImpl.select`)

- Lấy mọi bộ của cell, sort theo: **chưa nhận** → `available_at` cũ nhất (NULL coi là 1970) → `times_used` ASC → `id` ASC.
  Sort bằng Java vì một cell bị chặn trần (`max-sets-per-cell`, mặc định 8) nên chỉ vài chục row.
- Bỏ qua câu có `review_status = REJECTED`.
- Bỏ qua câu user **đã từng trả lời**: `study_answer.pool_question_id` (khác `question_id`, vì câu user làm là bản copy).
- Lấy đủ `needed` thì dừng; thiếu thì đi tiếp bộ kế tiếp → `served` có thể đến từ nhiều bộ
  (bộ đầu bị REJECTED vài câu vẫn đủ chỉ tiêu).

**Bước 2 — bù bằng bộ mới** (`topUp`)

- Điều kiện: `study.question-set.auto-create = true` **và** số bộ còn hiệu dụng của cell < `max-sets-per-cell`.
  "Còn hiệu dụng" = bộ có ít nhất 1 câu **không** REJECTED.
- Kích thước bộ mới: `max(shortfall, target-size)` nhưng không quá `max-target-size` (20) — thiếu 1 câu vẫn sinh cả bộ để lần sau khỏi gọi AI.
- Va chạm `DataIntegrityViolationException` (request khác vừa sinh cùng cell) → **chọn lại** từ bộ đã có thay vì làm hỏng request.
- Sinh bộ lỗi (`AIServiceException`) → 502 cho request hiện tại (không nuốt lỗi).

**Bước 3 — ghi usage** (`markServed`)

- Mỗi set đã cấp: `user_set_usage.use_count + 1`, `last_used_at = now`, **`available_at = NULL`** ("đang làm dở"), và `question_set.times_used + 1`.
- Không tìm thấy user → log warn và bỏ qua (không làm hỏng request).

**Bước 4 — copy câu**

- Bản copy giữ nội dung/đáp án/giải thích/archetype, bỏ `set_id` và `topic_id`, set `content_key/fingerprint/cache_key = NULL`,
  `pool_question_id = câu gốc.id`, `times_used = 0`.
- Chỉ *sau* khi copy được gán `topic` thì `StudyProgramServiceImpl` mới `saveAll` trong TX ngắn.

**Chưa có cooldown thật** (xem mục 15): không chỗ nào set `available_at` về tương lai, nên bộ đã học xong vẫn có thể được cấp lại ngay —
cái chặn lặp câu hiện tại là danh sách "câu đã trả lời", không phải cooldown.

## 6. Luồng C — nộp bài & chấm điểm

```
POST /study/topics/{topicId}/answer {questionId, answer}
```

1. **TX ngắn 1**: kiểm quyền sở hữu topic + đọc câu (`questionType`, `questionText`, `correctAnswer`, `explanation`).
2. Chấm:
   - `MCQ`: so `correct_answer` (key "A".."D") không phân biệt hoa/thường → 10.0 hoặc 0.0, `isCorrect` true/false. Không gọi AI.
   - `ESSAY`: gọi `aiQuestionService.evaluateAnswer(...)` **ngoài TX**.
3. **TX ngắn 2**: upsert `study_answer` theo `(topic_id, question_id)` — giữ **lần trả lời cuối**, `attempt_count + 1`,
   `submitted_at`, `graded_at`, và `ai_evaluation` = JSON của cả `AnswerEvaluationResponse`
   (mất JSON là mất feedback/modelAnswer — chỉ lưu điểm là không đủ).
4. Cập nhật tiến độ: `topic.completed_questions = min(số dòng answer, total_questions)`; đếm topic đã xong →
   `program.completed_topics`; đủ hết → `status = COMPLETED`, `completed_at = now`.

Chấm ESSAY (`AIQuestionServiceImpl.mapEvaluation`):

- AI trả `criteria[]` gồm `name`, `score`, `maxScore` → **server tự cộng** điểm tiêu chí (tối đa 10) và suy `isCorrect = score >= 6.0`.
  Lý do: tin `score` AI tự khai sẽ tạo ra case "8.5 điểm mà một tiêu chí 0 điểm".
- Thiếu `criteria` → mới dùng `score`/`is_correct` AI trả.
- `model_answer` phải tách khỏi `feedback`; AI không trả thì giữ `correct_answer` của câu gốc.
- `strengths` / `improvements` là mảng chuỗi.

## 7. Luồng D — đọc lại

| Route | Hành vi |
|---|---|
| `GET /study/programs` | program của user, mới nhất trước |
| `GET /study/programs/{id}` | kiểm sở hữu; không phải của user → 404 (không 403, tránh dò id) |
| `GET /study/programs/{id}/topics` | topic theo `topic_order` |
| `GET /study/topics/{topicId}/questions?page&size` | trả `id, skillTag, difficulty, questionType, questionText, options`. **Không trả `correctAnswer`/`explanation`** |
| `GET /study/history?page&size` | `skillCount` = số topic, `totalQuestions` = tổng, `answered`/`avgScore` từ aggregate trên `study_answer` |
| `GET /study/programs/{id}/answers?topicId=` | log nhóm theo topic; câu **chưa** trả lời vẫn có dòng với `score = null` |
| `GET /study/programs/{id}/summary` | xem dưới |

**Summary 2 tầng** (`ProgramSummaryServiceImpl`):

- `stats` luôn tính từ DB: `totalQuestions`, `answered`, `avgScore`, `bySkill`, `byArchetype`.
- `aiSummary` chỉ sinh khi `answered >= 3`; dưới ngưỡng trả `null` + `message` hướng dẫn.
- Cache: `study_program.ai_summary` + `ai_summary_at`. Chỉ gọi lại AI khi có câu trả lời **mới hơn** `ai_summary_at`
  → một program tốn tối đa 1 call/lần dữ liệu đổi, không phải mỗi lần mở màn.
- Đọc cache bằng `JsonNode` (chấp nhận cả `next_steps` snake_case); cache hỏng → gọi lại AI, không làm hỏng màn.
- Lỗi AI → vẫn trả `stats` + `message`, không 500/502 cả màn.
- Subtopic của câu trong summary lấy qua `pool_question_id` (bản copy không có `set_id`) để gợi ý `nextSteps`.

## 8. Luồng E — sinh bộ & hợp đồng AI

`QuestionSetServiceImpl.generate(ctx)` **không** `@Transactional`, trả object chưa persist (`PendingSet`).

**Chọn subtopic (chỉ khi skill đã có taxonomy ADMIN):**

1. Ứng viên = subtopic `ACTIVE` + `source = ADMIN` còn dưới `sets-per-subtopic` bộ.
2. Gửi danh sách ứng viên vào prompt (`coverage`); AI trả `concept` khớp → dùng row đó.
3. AI trả nhãn lạ → log warn, gán vào ứng viên đầu tiên (không tạo nhãn mới, không fail request).
4. Mọi subtopic đã đủ quota → gắn vào subtopic **ít bộ nhất** (vẫn tăng độ sâu, không chặn user).

Chưa có taxonomy → normalize `concept` của AI, trùng `subtopic_key` thì dùng lại, chưa có thì tạo row `AI_SUGGESTED` (persist ở bước sau).

**Dựng set:**

- `set_name = "<Level> <Skill> <n>"` (`Basic`/`Intermediate`/`Advanced`/`Mixed`), `n` = số bộ hiện có của cell + 1;
  đụng tên đã có thì thử `n+1` một lần, hàng rào thật là UNIQUE. Cắt phần tên skill (giữ số thứ tự) nếu vượt 120 ký tự.
- `archetype_quota` serialize từ `study.question-set.archetype-quota` (ảnh chụp, không cập nhật sau).

**Dựng câu:**

- Bỏ câu text rỗng; bỏ câu trùng `content_key` **trong cùng bộ** (thà thiếu câu còn hơn cả lô insert fail vì unique).
- `fingerprint = SkillKeys.fingerprint(skillKey, difficulty, type, language, text)`, `review_status = AUTO_APPROVED`, `source = "AI"`.
- Bộ lệch quota → chỉ log warn, **không** sinh lại, **không** chặn user. Không câu hợp lệ nào → `AIServiceException` (502).

**Prompt (`buildSetPrompt`)** gồm các khối: `theme` (1 bối cảnh chung + loại theme đã có), `archetype_quota` (đúng số câu theo dạng +
giải nghĩa 6 archetype), `coherence` (câu sau dựa câu trước nhưng tự trả lời được), `exclusions` (tối đa
`existing-text-limit` = 30 câu gần nhất của cell), `coverage` (subtopic ứng viên), `options_rule` (chỉ MCQ: đúng 4 option
`A..D`, `correct_answer` là key). Trả **chỉ JSON**: `{theme, concept, questions:[{question_text, options, correct_answer, explanation, archetype, difficulty}]}`.

Provider cấu hình ở `ai.*` (`AI_PROVIDER=openai|gemini`, `AI_MODEL`), `temperature 0.3`, `max-tokens 4096`.

## 9. Luồng F — admin hậu kiểm

Toàn bộ dưới `@PreAuthorize("hasRole('ADMIN')")` (`/api/v1/admin/**`).

| Route | Việc xảy ra |
|---|---|
| `GET /admin/question-sets?skillKey&difficulty&scope&page` | danh sách bộ; `skillKey` được normalize trước khi tìm |
| `GET /admin/question-sets/{id}` | câu của bộ + cảnh báo trùng chéo |
| `POST /admin/question-sets` | sinh bộ **trước** cho một cell (cùng prompt với luồng user), ghi `created_by` = admin; admin chỉ định `subtopicKey` thì row ADMIN được tạo trước để AI bị buộc vào nhãn đó; `setNames` cho đặt tên tay (tối đa 5, trùng thì tự lùi số) |
| `POST /admin/question-sets/{id}/questions` | thêm câu tay → `review_status = APPROVED`; trùng `content_key` trong skill → **409** |
| `PATCH /admin/question-sets/{id}/questions/{qid}` | duyệt/từ chối: `APPROVED` / `REJECTED`; câu REJECTED biến mất khỏi mọi lượt cấp mới (câu đã giao vẫn nằm trong lịch sử) |
| `GET /admin/question-sets/duplicates?skillKey` | các `content_key` xuất hiện ở ≥ 2 bộ của skill |
| `GET /admin/question-sets/coverage?skillKey` | mỗi subtopic ACTIVE một dòng: `setCount`, `questionCount`, `state` = `OK` / `MISSING` / `REVIEW` (nhãn AI luôn REVIEW) |
| `PUT /admin/skills/{skillKey}/subtopics` | upsert taxonomy theo `(skill_key, subtopic_key)`, `source = ADMIN`; không xoá row đang được `question_set` tham chiếu |
| `PATCH /admin/subtopics/{id}` | đổi `subtopic_name`; `subtopic_key` là identity nên không đổi |
| `POST /admin/subtopics/{id}/promote` | `AI_SUGGESTED → ADMIN`; nhãn đã `MERGED` → 400 |
| `POST /admin/subtopics/{id}/merge` | repoint `question_set.subtopic_id` sang đích, row nguồn `status = MERGED`; chỉ gộp trong cùng skill |

Điểm cần nhớ: **duyệt/từ chối nằm ở cấp câu**, không có `question_set.status`. Bộ mà mọi câu đều REJECTED tự động không còn
được chọn vì `usableSetCount` đếm theo câu còn phục vụ được.

## 10. Luồng G — interview (phiên avatar trả về bộ câu của bank)

`POST /api/v1/mock-interviews/prepare` (`InterviewSeedServiceImpl`, mục 16.15) là phần **đã chạy**. Quyết định cũ
"interview không query bank" (D15/D26) đã đổi 2026-11-30 vì không query thì mỗi JD phải tự sinh bộ, không tái dùng được gì.

1. JD → skill plan: `job.requiredSkills` tách theo `[,;|]` + `SkillKeys.normalize`; JD chưa khai thì match `job.position`
   với `position_catalog`. **User không chọn skill** — chỉ chọn JD, số câu, ngôn ngữ, style.
2. `k = clamp(ceil(questionCount / 5), 1, 4)` skill (không vượt số skill JD có); `questionCount` chia cho `k`, phần dư
   về các skill đầu theo thứ tự khai báo.
3. Mỗi skill lấy **một bộ** trong cell: ưu tiên `scope = INTERVIEW`, thiếu mới nhận bộ `STUDY`. Cell **trống hoàn toàn**
   mới sinh một bộ `scope = INTERVIEW` (một lần cho mỗi cell, rồi nằm lại bank — lần sau 0 call AI).
4. Cắt về `questionCount` theo **quota archetype của `style`** (`BALANCED` mặc định, `TECHNICAL`, `PROBLEM_SOLVING`),
   không phải round-robin như bản thiết kế đầu; thiếu archetype thì bù câu khác, thiếu hẳn thì `served < requested`.
5. Trả `InterviewSeedPlanResponse` (`style`, `difficulty`, `requested`, `served`, `questions[]` kèm `questionId`/`setId`).
   Đây là **câu nền của bank**; ngoài các bước trên không có logic riêng nào khác.
6. `POST /api/v1/mock-interviews` với `mode = AVATAR` + `style` là điểm nối vào phiên (mục 16.17): `start` gọi
   `InterviewSeedService.prepare` **trước** transaction (AI 3–10s), map `Seed.questionText` → `QuizQuestion` (options
   rỗng — AVATAR không chấm trắc nghiệm), rồi mới mở `TransactionTemplate` ghi `interview_session` +
   `interview_session_questions`; response trả `questions` + `questionCount` = số câu thật. Bank lỗi → phiên **vẫn mở**,
   `questions` rỗng để AI service tự sinh.
7. Ghi nhận + đánh giá vẫn là các API cũ: `/answer` (upsert theo `questionIndex`, trần 40 lượt) → `/finish` (tự tạo
   `interview_report` nếu chưa gọi `/evaluation`) hoặc `/evaluation` → `GET /report`.

FE phải chuyển `questions` nhận được sang `POST /api/v1/ai/session` (`SessionIn.questions`, tối đa 40) để avatar đọc
đúng câu của bank; MOCK/KNOWLEDGE **không** đổi (MOCK là trắc nghiệm chấm tại chỗ, không dùng câu ESSAY của bank).

## 11. Cấu hình

| Khóa | Mặc định | Có đọc? |
|---|---|---|
| `study.questions-per-topic` | 10 | có — số câu mỗi topic |
| `study.question-language` | en | có |
| `interview.question-language` | en | có — ngôn ngữ câu nền của `POST /mock-interviews/prepare` khi request để trống |
| `study.skill-options-limit` | 8 | có |
| `study.question-set.target-size` | 10 | có — kích thước bộ khi sinh |
| `study.question-set.max-target-size` | 20 | có — trần bộ sinh thêm |
| `study.question-set.existing-text-limit` | 30 | có — số câu đưa vào `exclusions` |
| `study.question-set.auto-create` | true | có — tắt để chỉ phục vụ câu đã có khi AI sự cố |
| `study.question-set.max-sets-per-cell` | 8 | có — trần sinh bộ theo cell |
| `study.question-set.sets-per-subtopic` | 1 | có — quota subtopic ADMIN |
| `study.question-set.archetype-quota.*` | 2/2/2/1/1/2 | có |
| `study.question-set.redo-after-days*`, `score-low/high-threshold` | 4/1/14, 6/8 | **chưa** — cooldown chưa implement; ngưỡng "đạt" đang hardcode `6.0` trong `AIQuestionServiceImpl` |
| `study.max-topics-per-program`, `study.auto-generate-on-cv-upload` | 10, true | **chưa** ai đọc (trần skill hardcode = 5) |
| `ai.provider/api-key/base-url/model/eval-model` | openai / gpt-4o-mini | có |

## 12. API (role USER trừ khi ghi khác)

```
GET    /api/v1/study/skill-options
POST   /api/v1/study/generate
GET    /api/v1/study/programs
GET    /api/v1/study/programs/{id}
GET    /api/v1/study/programs/{id}/topics
GET    /api/v1/study/topics/{topicId}/questions?page=&size=
POST   /api/v1/study/topics/{topicId}/answer
GET    /api/v1/study/history?page=&size=
GET    /api/v1/study/programs/{id}/summary
GET    /api/v1/study/programs/{id}/answers?topicId=

POST   /api/v1/mock-interviews/prepare            # câu nền phỏng vấn từ JD (mục 16.15)
POST   /api/v1/mock-interviews                    # mở phiên; AVATAR + style => trả kèm bộ câu của bank (mục 16.17)

ADMIN: /api/v1/admin/question-sets (GET, POST, GET /{id}, GET /duplicates, GET /coverage,
       POST /{id}/questions, PATCH /{id}/questions/{qid})
ADMIN: /api/v1/admin/skills/{skillKey}/subtopics (PUT)
ADMIN: /api/v1/admin/subtopics/{id} (PATCH), /{id}/promote (POST), /{id}/merge (POST)
```

Body/response mẫu + ghi chú quyền: `docs/api-inventory.csv` — STT 132–142 (admin ngân hàng câu hỏi), 143–152 (study),
153–163 (CV / vị trí / admin vị trí), 164–167 (chọn bộ + `mock-interviews/prepare`).
Lỗi thường gặp: 400 (thiếu CV/skill, > 5 skill, không xác định được position), 404 (không phải chủ sở hữu),
409 (trùng `content_key`), 502 (`AIServiceException`).

## 13. Bất biến — sửa code phải giữ

1. `SkillKeys.normalize` phải dùng **cùng một hàm** ở skill-options, generate, acquire, admin — lệch là tra sai cell.
2. Bản copy **không** được mang `set_id`, `content_key`, `fingerprint` (vướng unique).
3. Gọi AI **không** được nằm trong transaction giữ connection (generate, chấm ESSAY, summary đều tách TX).
4. Câu gốc không bao giờ bị sửa/xoá để phục vụ user; mọi thay đổi đi qua bản copy hoặc `review_status`.
5. Thiếu câu thì trả **ít hơn** (`served < requested`) và log warn — không trộn câu của bộ khác khi đang giữ mạch 1 bộ.
6. Không có cache/Redis: mọi lần đọc là DB. "Sinh bộ rồi trả ngay" không phải cache mà là ghi thật.

## 14. Kiểm thử

Harness offline (`scripts/testcheck/run-*.ps1`, tổng 451 test sau khi thêm màn chọn bộ + interview prepare + nối seed
vào phiên avatar):

| Bộ | Số test | Nội dung chính |
|---|---|---|
| `run-extra-tests.ps1` | 134 | bank/rotation/set/coverage/grading/summary/skill-selection/chọn bộ/interview planner + seed + nối phiên |
| `run-core-tests.ps1` | 124 | job, application, slot, cover letter, profile, review, order |
| `run-security-tests.ps1` | 89 | JWT, authorization, guard |
| `run-auth-tests.ps1` | 104 | register/login/reset/OAuth |

Test riêng của wave này: `QuestionBankServiceImplTest`, `QuestionSetRotationServiceImplTest`, `QuestionSetServiceImplTest`,
`QuestionSetAdminServiceTest` (gồm cả coverage/duplicates/subtopic), `AnswerGradingFlowTest`, `ProgramSummaryServiceTest`,
`SkillSelectionFlowTest`, `StudyProgramServiceImplTest`, `StudySetCatalogServiceImplTest`, `QuestionContentKeyTest`,
`AIQuestionServiceImplTest`, `InterviewQuestionPlannerTest`, `InterviewSeedServiceImplTest`, `MockInterviewServiceImplTest`.

15 class dùng `@Testcontainers` **không** chạy được trong harness (cần Docker/MySQL) → chỉ CI (`mvn -B clean test` trên ubuntu)
mới phủ, gồm toàn bộ IT của wave 003–012 (`AdminPermissionMatrixIntegrationTest`, `AvatarInterviewApiIntegrationTest`,
`UserSessionAndAvatarIntegrationTest`...).

## 15. Điểm còn mở (đừng giả định là đã có)

| # | Vấn đề | Hệ quả thực tế |
|---|---|---|
| 1 | **Cooldown chưa implement**: không chỗ nào set `available_at` tương lai | Bộ đã học xong vẫn được chọn lại ngay; câu lặp chỉ bị chặn nhờ "câu đã trả lời", và bộ có thể cạn dần |
| 2 | `POST /study/sets/{setId}/redo` (§7.5) **vẫn chưa có**, nhưng đã có đường tương đương: `POST /study/generate` với `setId` (bộ đã làm hết thì cấp lại từ đầu, không gọi AI) | FE dùng `setId` trong `POST /study/generate`; chỉ cần endpoint riêng nếu muốn redo **không** tạo chương trình mới |
| 3 | `QuestionSpecifications` là code chết | Truy vấn thật nằm ở repository method; đừng sửa file này rồi tưởng có tác dụng |
| 4 | `createSet` persist lồng trong bank impl | Muốn tái dùng cho interview phải tách generator trước |
| 5 | Config chưa ai đọc: `redo-after-*`, `score-*-threshold`, `max-topics-per-program`, `auto-generate-on-cv-upload` | Đổi các key này **không** đổi hành vi |
| 6 | Topic đã tạo không tự bù câu | Admin thêm câu vào bộ chỉ giúp lượt cấp sau; muốn có câu mới phải tạo chương trình mới |
| 7 | Index `idx_question_pool_cell` giữ tên cũ | Chỉ là tên, không ảnh hưởng logic |
| 8 | 3 API chọn bộ (`/study/subtopics`, `GET`/`POST` `/study/question-sets`) chỉ có unit test | Không có test HTTP-level vì harness offline không chạy `@SpringBootTest`; phần validate request (`@Valid`) chỉ được kiểm bởi CI |
| 9 | Seed **đã nối** cho AVATAR có `style` (mục 16.17), nhưng FE vẫn phải tự chuyển `questions` sang `POST /api/v1/ai/session` | Quên forward `questions` ⇒ avatar đọc câu tự sinh dù BE đã trả bộ câu; `app/interview_prompt.py` vẫn chưa có |
| 10 | Interview **không ghi `user_set_usage`** và cấp bộ theo `id` (không xếp theo cooldown) | Hai buổi liên tiếp cùng JD có thể nhận đúng cùng một bộ |
| 11 | `prepare` mới có unit test (`InterviewSeedServiceImplTest` dùng mock repository) | Chưa phủ `@Valid` của `PrepareInterviewRequest`, chưa phủ role 403 — chỉ CI |

Chi tiết + cách kiểm chứng từng mục: `spec/known-gaps.md`, mục "Ngân hàng câu hỏi + study program".

---

## 16. Luồng chạy chi tiết (dữ liệu → phương thức → phương thức phụ → lưu ý)

Mỗi mục đọc theo thứ tự: **Dữ liệu vào** → **Chuỗi gọi** (controller → service → phương thức phụ) → **Ghi DB** → **Lưu ý**.

### 16.1 `GET /study/skill-options`

- **Dữ liệu vào**: `userId` từ JWT; bảng `user_cv`, `user_skill`.
- **Chuỗi gọi**: `StudyProgramController.getSkillOptions(Authentication)` → `SkillOptionServiceImpl.getSkillOptions(userId)`
  → `userCvRepository.findTopByUserIdOrderByUpdatedAtDesc` → `userSkillRepository.findByCvId`
  → `SkillKeys.normalize` + `proficiencyRank` (merge trùng) → sort tên → `toDifficulty`.
- **Ghi DB**: không (readOnly).
- **Lưu ý**: 0 call AI; chưa có CV → `List.of()`; `recommended` là 3 dòng đầu **sau sort A→Z**, không phải theo điểm;
  `suggestedDifficulty` chỉ là gợi ý cho FE, generate vẫn dùng đúng difficulty user gửi.

### 16.2 `POST /study/generate` — tạo chương trình

- **Dữ liệu vào**: `userId`, body `GenerateProgramRequest` (`programType?`, `targetPosition?`, `questionsPerTopic?`, `skills[{skillName, difficulty}]`);
  bảng `user_cv`, `user_skill`, `question_set`, `question`, `skill_subtopic`, `user_set_usage`, `study_answer`.
- **Chuỗi gọi**: `StudyProgramController.generateProgram` → `StudyProgramServiceImpl.generateProgram(user, request)`
  1. `userCvRepository.findByUserId` — thiếu CV → 400.
  2. `cvService.getCv(userId)` — đọc CV đã chuẩn hoá.
  3. `resolvePosition(request, cvData)` — request → `cv.targetPosition` → `suggestedPositions[0]` → 400.
  4. `resolveSkillPlans(request.getSkills())` — `SkillKeys.normalize` từng skill, `higherDifficulty` (so `ordinal`), chặn > 5.
  5. `resolveQuestionsPerTopic(request)` — kẹp 1..50, mặc định `study.questions-per-topic`.
  6. `transactionTemplate.execute` → `programRepository.save(StudyProgram)` **(TX1)**.
  7. Lặp từng skill → `createTopic(...)`:
     - `skills[].setId` **null** → `questionBankService.acquire(position, skillName, difficulty, ESSAY, questionLanguage, perTopic, userId)` — **ngoài TX** (mục 16.3).
     - `skills[].setId` **có giá trị** → `questionBankService.acquireFromStudy(..., setId, userId)` — cấp **cả bộ** đó, bỏ qua `perTopic` (mục 16.14).
     - `questionSetRepository.findById(acquired.setId())` để lấy `theme` cho tiêu đề topic.
     - `transactionTemplate.execute` → `topicRepository.save(StudyTopic)` → `q.setTopic(saved)` → `questionRepository.saveAll(acquired.questions())` **(TX2)**.
  8. `program.setTotalTopics(số skill)` → `programRepository.save` → `toProgramResponse`.
- **Ghi DB**: `study_program` (2 lần: shell rồi tổng topic), `study_topic`, `question` (bản copy),
  cộng thêm bảng do `acquire` ghi (`question_set`, `question`, `user_set_usage`, `skill_subtopic`).
- **Lưu ý**: AI chạy ngoài TX nhưng **trong** request → 1 skill = 1 call AI nếu cell còn chỗ;
  `topic.totalQuestions = served` có thể < yêu cầu (log warn, topic không tự dài thêm); khi user chọn bộ
  (`setId`) thì `totalQuestions` = số câu dùng được của bộ, **không** bị kẹp bởi `questionsPerTopic`;
  câu user nhận là **bản copy** nên đổi/xoá câu gốc sau đó không ảnh hưởng topic đã tạo;
  `programType` lấy từ request (`STUDY` mặc định) — `INTERVIEW` không đi qua luồng này (chỉ `prepare` sinh bộ scope đó).

### 16.3 `QuestionBankService.acquire` — cấp câu (gọi từ 16.2)

- **Dữ liệu vào**: `skillTag`, `difficulty`, `type`, `language`, `needed`, `userId`; `position` **không dùng**.
- **Chuỗi gọi**: `QuestionBankServiceImpl.acquire(...)`
  1. `SkillKeys.normalize(skillTag)` + `normalizeLanguage(language)`.
  2. `rotationService.select(skillKey, difficulty, type, language, needed, userId)`:
     - `prioritizedSets` → `setsOfCell` (`questionSetRepository.findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc`)
       + `usageBySet` (`userSetUsageRepository.findByUserId`) + `availableAt` (NULL → 1970).
     - `answeredPoolIds` (`studyAnswerRepository.findAnsweredPoolQuestionIds`) → loại câu đã làm.
     - `servableQuestions` (`questionRepository.findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc`) → bỏ câu REJECTED.
  3. `canGrowCell(...)` → `properties.isAutoCreate()` + `rotationService.usableSetCount(...)`
     (⇒ `setsOfCell` + `questionRepository.countBySetIdAndReviewStatusNot`).
  4. Nếu vẫn thiếu → `topUp(...)`:
     - `createSet(...)` → dựng `SetGenerationContext` → `questionSetService.generate(ctx)` → `aiQuestionService.generateSet`
       → `openAiClient.chatJson`; trong đó `activeAdminSubtopics`, `subtopicsUnderQuota`, `buildSet` (`allocateSetName`),
       `buildQuestions` (`QuestionContentKey.of`, `SkillKeys.fingerprint`), `warnOnQuotaMismatch`.
     - `skillSubtopicRepository.save` (nếu subtopic mới) → `questionSetRepository.save` → `questionRepository.saveAll`.
     - `mergeUnique(picked, fresh.questions(), needed)`.
     - `DataIntegrityViolationException` → `rotationService.select` lại rồi merge (request khác vừa sinh cùng cell).
  5. `rotationService.markServed(userId, setIds)` → `userRepository.findById` → `userSetUsageRepository.findByUserIdAndSetId`
     (hoặc tạo mới với `questionSetRepository.getReferenceById`) → `save` → `questionSetRepository.findById/save` (+`times_used`).
  6. `copyForAssignment(source)` cho từng câu — record mới, **chưa persist**.
- **Ghi DB**: `question_set`, `question`, `skill_subtopic` (khi sinh bộ), `user_set_usage`, `question_set.times_used`.
- **Lưu ý**: không có `@Transactional` — transaction do caller mở; câu trả về chưa có `id` nên `topic` phải được gán
  trước `saveAll`; `served < requested` là hành vi hợp lệ (đạt trần cell / cạn câu); `available_at` luôn bị set `NULL`
  (chưa có cooldown — mục 15).

### 16.4 `POST /study/topics/{topicId}/answer` — chấm điểm

- **Dữ liệu vào**: `userId`, `topicId`, body `{questionId, answer}`; bảng `study_topic`, `question`, `study_answer`, `study_program`.
- **Chuỗi gọi**: `StudyProgramController.submitAnswer` → `StudyProgramServiceImpl.submitStudyAnswer`
  1. **TX1** `loadAnswerTarget` → `findOwnedTopic` (`topicRepository.findById` + so `program.user.id` → sai = 404)
     → `questionRepository.findByIdAndTopicId` → record `AnswerTarget`.
  2. `MCQ`: `gradeMultipleChoice` (không AI). `ESSAY`: `aiQuestionService.evaluateAnswer` → `buildEvalPrompt`
     → `openAiClient.chatJson` → `mapEvaluation` → `parseCriteria` / `criteriaScore` / `stringList` — **ngoài TX**.
  3. **TX2** `findOwnedTopic` + `findByIdAndTopicId` → `recordAnswer` → `studyAnswerRepository.findByTopicIdAndQuestionId`
     (upsert) → `serializeEvaluation` → `save` → `updateProgress` (`countByTopicId`, `topicRepository.save`,
     `findByProgramIdOrderByTopicOrderAsc`, `programRepository.save`).
- **Ghi DB**: `study_answer`, `study_topic.completed_questions`, `study_program.completed_topics/status/completed_at`.
- **Lưu ý**: nộp lại **tốn thêm 1 call AI** cho ESSAY (`attempt_count` không giới hạn); MCQ so key `A..D`
  không phân biệt hoa/thường → 10.0/0.0; `completed_questions = min(số dòng answer, total_questions)` nên câu bị bỏ
  khỏi topic không làm kẹt tiến độ; JSON `ai_evaluation` hỏng khi đọc chỉ mất feedback, điểm vẫn còn.

### 16.5 `GET /study/programs/{id}/summary` — nhận xét tổng

- **Dữ liệu vào**: `userId`, `programId`; `study_program`, `study_topic`, `study_answer`, `question`.
- **Chuỗi gọi**: `getSummary` → `ProgramSummaryServiceImpl.getSummary(userId, programId)`
  1. **TX1** `transactionTemplate.execute(load(...))` → `programRepository.findByIdAndUserId`
     → `topicRepository.findByProgramIdOrderByTopicOrderAsc` → `studyAnswerRepository.findByTopicIdInOrderBySubmittedAtAsc`
     → `subtopicKeys` (`questionRepository.findSubtopicKeysByIds`) → tính `stats` (bySkill/byArchetype).
  2. `answered < 3` → trả `stats` + `message`, **0 call AI**.
  3. Stale? (`latestSubmittedAt > aiSummaryAt` hoặc chưa có cache) → ngược lại `readCache` (`objectMapper.readTree`).
  4. `aiQuestionService.evaluateProgramProgress(samples)` → `openAiClient.chatJson` → `cache(...)`
     (**TX2**: `programRepository.findById` + `save` `ai_summary`/`ai_summary_at`).
- **Ghi DB**: `study_program.ai_summary`, `ai_summary_at` (chỉ khi sinh mới).
- **Lưu ý**: AI lỗi → vẫn 200 với `stats` + `message`; `stats` **không** đọc cache;
  mỗi lần có answer mới mới gọi lại AI (một program ≈ 1 call / lần dữ liệu đổi); cache snake_case vẫn đọc được.

### 16.6 Các route chỉ đọc

- `GET /study/programs` → `findByUserIdOrderByCreatedAtDesc` → `toProgramResponse`.
- `GET /study/programs/{id}` → `findOwnedProgram` (`programRepository.findByIdAndUserId` → 404).
- `GET /study/programs/{id}/topics` → `findOwnedProgram` + `topicRepository.findByProgramIdOrderByTopicOrderAsc`.
- `GET /study/topics/{topicId}/questions` → `findOwnedTopic` + `questionRepository.findByTopicId(topic.getId(), pageable)`
  → `toQuestionResponse` (`parseOptions`).
- `GET /study/history` → `programRepository.findByUserIdOrderByCreatedAtDesc(pageable)`
  + `topicRepository.findByProgramIdInOrderByTopicOrderAsc` + `studyAnswerRepository.aggregateByProgramIds`.
- `GET /study/programs/{id}/answers` → `findOwnedProgram` + topic (lọc `topicId` nếu có)
  + mỗi topic `studyAnswerRepository.findByTopicIdOrderBySubmittedAtAsc` + `questionRepository.findByTopicId`
  → `toQuestionAnswer` (+`parseEvaluation`).
- **Lưu ý**: toàn bộ `@Transactional(readOnly = true)`, 0 call AI; response câu hỏi **không** chứa
  `correctAnswer`/`explanation`; log trả cả câu chưa trả lời (`score = null`); lỗi quyền trả 404 chứ không 403.

### 16.7 `POST /admin/question-sets` — admin sinh bộ trước

- **Dữ liệu vào**: body `AdminQuestionSetCreateRequest` (`scope`, `skillName`, `difficulty`, `questionType`,
  `language?`, `targetSize?`, `subtopicKey?`, `setNames[]?`); `SecurityContext` để lấy admin id.
- **Chuỗi gọi**: `QuestionSetAdminController.createSet` → `QuestionSetAdminServiceImpl.createSet`
  1. `requireSkillKey` (`SkillKeys.normalize` → rỗng = 400), `normalizeLanguage`, `resolveTargetSize` (kẹp 1..`max-target-size`).
  2. `subtopicKey?` → `requireOrCreateAdminSubtopic` (`findBySkillKeyAndSubtopicKey` hoặc `save` row `ADMIN/ACTIVE`).
  3. Dựng `SetGenerationContext` với `existingConcepts` + `existingThemes` + `existingTexts` (limit 30).
  4. `questionSetService.generate(ctx)` — **AI, ngoài TX** (mục 16.3 bước 4).
  5. `pending.set().setSubtopic(requested)` (ghi đè nhãn AI chọn), `setCreatedBy(currentAdminId())`
     (`SecurityUtils.getCurrentUser`, lỗi → null), `applyRequestedName` (thử từng tên, trùng thì giữ tên BE cấp).
  6. `transactionTemplate.execute(persist)`: `skillSubtopicRepository.save` (nếu subtopic chưa có id)
     → `questionSetRepository.save` → `questionRepository.saveAll`.
  7. `toDetail` → `toSummary` (`countBySetId`, `countBySetIdAndReviewStatusNot`) + `duplicatesOf` → `findDuplicates`
     (`questionRepository.findCrossSetDuplicates`).
- **Ghi DB**: `skill_subtopic` (nếu có), `question_set`, `question`.
- **Lưu ý**: `setNames` chỉ là gợi ý (trùng → bỏ, không 409); AI lỗi → 502 và **không ghi gì**;
  admin tạo bộ **không** đi qua `user_set_usage` (chưa ai nhận).

### 16.8 Admin thêm câu / duyệt câu

- `POST /admin/question-sets/{id}/questions`: `addQuestion` → `requireSet` (`questionSetRepository.findById`)
  → `QuestionContentKey.of(text)` → `questionRepository.existsBySkillKeyAndContentKey` → trùng = **409**
  → build `Question` (`set_id`, `topic = null`, `review_status = APPROVED`, `source = ADMIN`) → `serializeOptions` → `save`.
- `PATCH /admin/question-sets/{id}/questions/{qid}`: `updateQuestionReviewStatus` → `findByIdAndSetId` (sai bộ = 404)
  → `setReviewStatus` → `save`.
- **Lưu ý**: `REJECTED` chỉ chặn **lượt cấp mới**; bản copy đã giao và `study_answer` cũ giữ nguyên;
  thêm câu vào bộ **không** làm topic đã tạo dài thêm (chỉ lượt cấp sau mới thấy);
  API này không gửi lại `content_key` cho admin nên FE so trùng phải dựa vào `GET /duplicates`.

### 16.9 Admin coverage / danh sách bộ

- `GET /admin/question-sets`: `getSets` → `questionSetRepository.search(normalizedKey, difficulty, scope, pageable)` → `toSummary`.
- `GET /admin/question-sets/{id}`: `getSet` → `requireSet` + `findBySetIdOrderByArchetypeAscIdAsc` → `toDetail`
  (thêm `duplicateWarnings` chỉ cho `content_key` có trong bộ này).
- `GET /admin/question-sets/duplicates`: `findDuplicates` → `questionRepository.findCrossSetDuplicates(skillKey)`.
- `GET /admin/question-sets/coverage`: `getCoverage` → `findBySkillKeyOrderBySortOrderAscIdAsc` → lọc `ACTIVE`
  → `toCoverageRow` (`countBySubtopicId`, `countBySetSubtopicId`, `state`, `message`).
- **Lưu ý**: `state` chỉ 3 giá trị và ưu tiên `REVIEW` (nhãn AI) > `MISSING` (0 bộ) > `OK`; subtopic `MERGED`
  không xuất hiện; `questionCount` đếm câu **trong bộ**, không phải số câu đã cấp cho user.

### 16.10 Admin taxonomy subtopic

- `PUT /admin/skills/{skillKey}/subtopics`: `saveSubtopics` (`@Transactional`) → `requireSkillKey` → lặp item:
  `SkillKeys.normalize(key)` → `findBySkillKeyAndSubtopicKey` hoặc tạo mới (`sortOrder = index`) → set
  `name`/`source = ADMIN`/`status = ACTIVE` → `save` → `listSubtopics`.
- `PATCH /admin/subtopics/{id}`: `renameSubtopic` → `requireSubtopic` → `trimName(…, subtopicKey)` → `save`.
- `POST /admin/subtopics/{id}/promote`: `promoteSubtopic` → `MERGED` thì 400 → `source = ADMIN` → `save`.
- `POST /admin/subtopics/{id}/merge`: `mergeSubtopic` → validate (`targetId`, khác chính nó, cùng `skill_key`, đích `ACTIVE`)
  → `questionSetRepository.findBySubtopicId(source)` → `setSubtopic(target)` → `saveAll` → nguồn `status = MERGED` → `save`.
- **Lưu ý**: **không có API xoá** subtopic — gộp là cách duy nhất để "bỏ" nhãn, và bộ câu vẫn giữ nguyên câu;
  `subtopic_key` là identity, không đổi được; gửi lại `PUT` với key của nhãn đã `MERGED` sẽ **hồi sinh** row đó
  thành `ADMIN/ACTIVE` (row được tái dùng, không tạo bản trùng).

### 16.11 `GET /study/subtopics` — subtopic để chọn trong form tạo bộ

- **Dữ liệu vào**: query `skillName` (bắt buộc), `jwt` user; bảng `skill_subtopic`, `question_set`.
- **Chuỗi gọi**: `StudySetController.getSubtopics` → `StudySetCatalogServiceImpl.listSubtopics(skillName)`
  → `SkillKeys.normalize` (rỗng = trả `[]`) → `skillSubtopicRepository.findBySkillKeyAndStatusOrderBySortOrderAscIdAsc(skillKey, ACTIVE)`
  → mỗi dòng: `countBySubtopicId` (đếm **mọi** độ khó) → `StudySubtopicResponse`.
- **Ghi DB**: không (`readOnly`).
- **Lưu ý**: subtopic thuộc **skill**, không thuộc độ khó — cùng một nhãn có thể có bộ EASY và bộ ADVANCED;
  `setCount` vì vậy **không** dùng để đo quota (quota `sets-per-subtopic` đếm theo từng độ khó).

### 16.12 `GET /study/question-sets` — danh sách bộ của một cell

- **Dữ liệu vào**: query `skillName`, `difficulty` (bắt buộc), `type` (mặc định `ESSAY`), `language`;
  bảng `question_set`, `question`, `study_answer`, `user_set_usage`.
- **Chuỗi gọi**: `StudySetController.getQuestionSets` → `StudySetCatalogServiceImpl.listSets(...)`
  1. `SkillKeys.normalize(skillName)`, `normalizeLanguage` (rỗng → `en`).
  2. `rotationService.prioritizedSetIds(...)` — **dùng chung** hàm sắp của rotation, nên bộ đầu danh sách đúng là bộ
     hệ thống sẽ cấp nếu user không chọn.
  3. `questionSetRepository.findAllById` → `studyAnswerRepository.findAnsweredPoolQuestionIds(userId)`
     → `userSetUsageRepository.findByUserId` (lọc theo tập id của cell).
  4. Mỗi bộ: `findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(REJECTED)` để đếm `totalQuestions`/`answeredCount`.
- **Ghi DB**: không (`readOnly`).
- **Lưu ý**: trả **cả** bộ đã làm hết (`status = COMPLETED`) để user chọn học lại; `availableAt` chỉ để FE hiện
  "còn X ngày", **không** ẩn bộ đi (cooldown chưa chặn — mục 15.1); trả `[]` khi cell chưa có bộ.

### 16.13 `POST /study/question-sets` — user tự tạo bộ (chỗ duy nhất gọi AI trong luồng chọn bộ)

- **Dữ liệu vào**: body `CreateQuestionSetRequest` (`skillName`, `difficulty` bắt buộc; `questionType`,
  `targetSize` 5..20, `subtopicKey`, `focus` **optional**); bảng `question_set`, `question`, `skill_subtopic`.
- **Chuỗi gọi**: `StudySetController.createQuestionSet` → `StudySetCatalogServiceImpl.createSet(userId, request)`
  → `QuestionBankServiceImpl.createSetForUser(...)`
  1. `SkillKeys.normalize`, `normalizeLanguage`, `properties.isAutoCreate()` (tắt = 400).
  2. `rotationService.usableSetCount(cell) >= max-sets-per-cell` → **400** (trần cell áp dụng cả cho bộ user tạo).
  3. `createSet(...)` → `QuestionSetServiceImpl.generate(ctx)`: `requestedSubtopic` tra `(skill_key, subtopic_key)`;
     không có hoặc `MERGED` → **400** (không tự tạo nhãn mới); subtopic đã đủ `sets-per-subtopic` **trong đúng độ khó** → **400**.
  4. `subtopic` (nếu chưa có id) → `question_set` → `question` (`saveAll`).
- **Ghi DB**: `skill_subtopic` (chỉ khi nhãn mới do AI đặt), `question_set`, `question` — **không** ghi `user_set_usage`
  (bộ mới chưa ai nhận).
- **Lưu ý**: bộ tạo ra là **tài sản dùng chung** (không có `user_id`), nên user khác cũng thấy trong
  `GET /study/question-sets`; `subtopicKey`/`focus` để trống thì AI tự chọn như luồng `topUp`; response trả số câu
  đọc lại từ DB với `answeredCount = 0` (chưa ai nhận bộ).

### 16.14 `QuestionBankService.acquireFromStudy` — cấp **cả bộ** user chọn (gọi từ 16.2)

- **Dữ liệu vào**: `skillTag`, `difficulty`, `type`, `language`, `setId`, `userId`; `position` **không dùng**.
- **Chuỗi gọi**: `QuestionBankServiceImpl.acquireFromStudy(...)`
  1. `SkillKeys.normalize` + `normalizeLanguage`; `questionSetRepository.findById(setId)` — không có → **404**.
  2. `assertSetMatchesCell` — `skill_key` / `difficulty` / `question_type` / `language` phải khớp request, lệch → **400**
     (chặn user gửi setId của cell khác).
  3. `questionRepository.findBySetIdAndReviewStatusNotOrderByArchetypeAscIdAsc(setId, REJECTED)` — **toàn bộ** câu dùng được.
  4. `studyAnswerRepository.findAnsweredPoolQuestionIds(userId)` → bỏ câu đã trả lời; nếu bỏ hết thì lấy lại **cả bộ**
     (đó là "học lại", không phải lỗi).
  5. `rotationService.markServed(userId, [setId])`.
- **Ghi DB**: `user_set_usage` (`use_count + 1`, `last_used_at = now`, `available_at = null`); câu trả về là bản copy
  **chưa** save — `createTopic` mới ghi.
- **Lưu ý**: **không** cắt theo `questionsPerTopic`, **không** gọi AI, **không** bù từ bộ khác; `requested` = số câu dùng
  được của bộ nên không có cảnh báo `served < requested`; `acquire` (mục 16.3) mới là đường "cắt theo số câu".

### 16.15 `POST /mock-interviews/prepare` — câu nền cho một buổi phỏng vấn

- **Dữ liệu vào**: body `PrepareInterviewRequest` (`jobId` bắt buộc; `questionCount` 3..10, mặc định 5; `language`,
  `style` optional); bảng `job_description`, `position_catalog`/`position_required_skill`, `question_set`, `question`.
- **Chuỗi gọi**: `MockInterviewController.prepare` (`@PreAuthorize("hasRole('USER')")`) →
  `InterviewSeedServiceImpl.prepare(userId, request)`
  1. `jobRepository.findByIdAndDeletedAtIsNull` — không có → **404**.
  2. `resolveSkills(job)`: `requiredSkills` tách theo `[,;|]`, dedupe bằng `SkillKeys.normalize`; JD trống thì
     `positionCatalogRepository.findActiveWithSkills()` match `job.position` (trùng title/slug trước, sau đó chứa nhau)
     → `PositionRequiredSkill.skillName`. **Không** suy từ CV hay `study_topic.skill_tag`. Rỗng → **400**.
  3. `planner.skillCount` = `clamp(ceil(questionCount / 5), 1, 4)`, không vượt số skill JD có → `planner.skillQuotas`
     (phần dư về skill đầu); `planner.difficultyOf(experienceLevel, title)` — `intern/fresher/junior/entry/thực tập` →
     BEGINNER, `senior/lead/principal/staff/manager/trưởng` → ADVANCED, còn lại INTERMEDIATE.
  4. Mỗi skill: `questionBankService.acquireForInterview(skill, difficulty, language, quota_i)` (mục 16.16); gom câu và
     loại trùng theo `question.id` (hai skill có thể trỏ cùng một câu), gom `setId` đã dùng để log.
  5. `planner.trim(pool, planner.archetypeQuota(questionCount, style))`; rỗng → **400** (`Chưa có câu hỏi nào...`).
- **Ghi DB**: **chỉ** khi cell trống và bank sinh bộ mới (`skill_subtopic`, `question_set` với `scope = INTERVIEW`,
  `question`); **không** ghi `user_set_usage`, không tạo `interview_session`, không ghi `interview_answer`.
- **Lưu ý**: trả **câu gốc của bank** (`questionId`, `setId`) chứ không phải bản copy — `trim` chỉ chọn subset, không sửa
  dữ liệu; `served` có thể nhỏ hơn `requested` (cell thiếu câu) mà không lỗi, FE đọc `served` để biết buổi dài bao nhiêu;
  độ khó đi theo JD nên cùng một skill phục vụ được nhiều mức; không có `@Transactional` quanh cả luồng vì bước sinh bộ
  gọi AI 3–10s (giữ connection sẽ cạn pool, cùng lý do với study program).

### 16.16 `QuestionBankService.acquireForInterview` — cấp câu nền theo cell (gọi từ 16.15)

- **Dữ liệu vào**: `skillTag`, `difficulty`, `language`, `needed`; **không** có `userId` (interview không ghi usage).
- **Chuỗi gọi**: `QuestionBankServiceImpl.acquireForInterview(...)`
  1. `needed <= 0` → `InterviewAcquisition.empty`; `SkillKeys.normalize` + `normalizeLanguage`.
  2. `preferredInterviewSet`: `findBySkillKeyAndDifficultyAndQuestionTypeAndLanguageOrderByIdAsc(skillKey, difficulty, ESSAY, language)`
     → lọc `scope = INTERVIEW`, lấy bộ **đầu tiên có câu**; không có thì lấy bộ đầu tiên có câu trong cell (nhận cả `STUDY`).
  3. Không có bộ và `canGrowCell` (bật `auto-create` + `usableSetCount < max-sets-per-cell`) → `generateInterviewSet`:
     `targetSize = clamp(needed, target-size, max-target-size)`, `createSet(..., QuestionSetScope.INTERVIEW, null, null)`;
     va chạm unique (`DataIntegrityViolationException`) thì query lại bộ đã có thay vì trả lỗi.
  4. Câu trả về = `servableQuestions(setId)` (`review_status != REJECTED`).
- **Ghi DB**: chỉ ở bước 3.
- **Lưu ý**: **không** cắt theo `needed` (cắt là việc của `InterviewQuestionPlanner` vì phải nhìn cả pool để chia archetype),
  **không** ghi `user_set_usage`, **không** bù từ bộ khác; log `interview cell=… generated=… served=…/needed`.

### 16.17 `POST /mock-interviews` — mở phiên avatar kèm bộ câu của bank (gọi từ 16.15)

- **Dữ liệu vào**: body `StartInterviewRequest` (`mode`, `jobId`, `topic`, `questionCount` 3..10, `style`); bảng
  `job_description`, `question_set`, `question`, rồi `interview_session` + `interview_session_questions`.
- **Chuỗi gọi**: `MockInterviewController.start` → `MockInterviewServiceImpl.start`
  1. `seedQuestions(candidate, request)`: chỉ chạy khi `mode = AVATAR` **và** `style != null`; dựng `PrepareInterviewRequest`
     rồi gọi `interviewSeedService.prepare` (mục 16.15) — **ngoài** transaction vì bước này có thể gọi AI 3–10s (giữ
     connection sẽ cạn pool). `Seed.questionText` → `QuizQuestion.of(text, List.of(), 0)`.
     `RuntimeException` → log warn, trả `List.of()`; lỗi bank **không** chặn buổi phỏng vấn.
  2. `new TransactionTemplate(transactionManager).execute(...)` → `persistNewSession` (giữ nguyên nhánh MOCK/KNOWLEDGE)
     → `sessionRepository.save` → `InterviewSessionResponse.from(saved, 0)` **trong** transaction (đọc `job` LAZY).
- **Ghi DB**: `interview_session` (1 dòng) + `interview_session_questions` (`idx` theo thứ tự câu nền, `options` = `[]`).
- **Lưu ý**: `questionCount` trong response = **số câu thật** khi `questions` khác rỗng (xin 5 mà bank chỉ có 3 ⇒ trả 3),
  rỗng thì giữ `questionCount` của request làm trần cho AI service; không gửi `style` ⇒ giữ hành vi cũ (0 dòng
  `interview_session_questions`), nên IT `AvatarInterviewApiIntegrationTest` không đổi; MOCK không đi qua bank.
- **Nối AI service**: FE chuyển `questions` sang `POST /api/v1/ai/session` (`SessionIn.questions`, tối đa 40); Python nạp
  sẵn `session.questions[i]` nên `/question` + `/speak` đọc đúng câu của bank và `cap = min(cap, len(seeds))`.
