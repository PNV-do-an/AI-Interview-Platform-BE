# Báo cáo lỗi — luồng phỏng vấn (interview flow)

Ngày rà: 2026-11-30. Phạm vi: luồng "vào interview → nhập JD + InterviewStyle → lấy bộ câu → ghi lại câu hỏi
→ đánh giá → trả kết quả", gồm BE (`MockInterviewServiceImpl`, `InterviewSeedServiceImpl`,
`QuestionBankServiceImpl`, `InterviewQuestionPlanner`, `InterviewAiEngine`, `AvatarReportEvaluator`, DTO/entity)
và AI service (`app/main.py`, `app/sessions.py`).

Cách rà: đọc code + đối chiếu ràng buộc DB/annotation; **không** chạy lại test (harness offline đang xanh
134/134 extra + 124/124 core). Mỗi mục ghi rõ bằng chứng `file:dòng` để sửa xong kiểm chứng lại được.

## 0. Tổng hợp

| Mã | Chức năng | Mức | Tóm tắt |
|---|---|---|---|
| F1-01 | Phiên MOCK / KNOWLEDGE | Cao | Mọi câu trắc nghiệm có đáp án đúng là option 0 ⇒ chọn A là 100% |
| F1-02 | Phiên MOCK / KNOWLEDGE | Cao | Câu hỏi và distractor sinh từ template cứng, không theo nội dung JD |
| F2-01 | Nối seed vào phiên AVATAR | Cao | Câu nền > 2000 ký tự làm `POST /mock-interviews` trả 500 |
| F2-02 | Nối seed vào phiên AVATAR | Cao | Không có `language` ⇒ phiên avatar luôn dùng cell `en` |
| F2-03 | Nối seed vào phiên AVATAR | Trung bình | Trần lượt cố định 40, không theo số câu nền |
| F2-04 | Nối seed vào phiên AVATAR | Trung bình | Nuốt mọi `RuntimeException`, log mất stack trace |
| F2-05 | Nối seed vào phiên AVATAR | Thấp | `interview_sessions.question_count` không khớp số câu thật |
| F3-01 | Gom câu nền / planner | Trung bình | Câu bị nhóm theo archetype, không theo mạch phỏng vấn |
| F3-02 | Gom câu nền / planner | Thấp | Chỉ dedupe theo `question.id`, trùng chữ giữa 2 skill vẫn lọt |
| F3-03 | Gom câu nền / planner | Thấp | `toSeed` đọc proxy lazy khi entity đã detached (dễ vỡ khi đổi fetch) |
| F4-01 | Ngân hàng câu hỏi | Trung bình | `createSet` ghi 3 bảng không transaction ⇒ rác khi va chạm unique |
| F4-02 | Ngân hàng câu hỏi | Thấp | N+1 khi chọn bộ trong cell (query câu cho từng set, rồi query lại) |
| F5-01 | Kết quả & báo cáo | Trung bình | AVATAR không `style`: `questionCount=5` nhưng `totalQuestions=0` |
| F5-02 | Kết quả & báo cáo | Trung bình | `answeredCount` tính cả bản nháp STT |
| F6-01 | Hợp đồng API / DTO | Trung bình | `PrepareInterviewRequest.language` không validate |
| F6-02 | Hợp đồng API / DTO | Thấp | FE gọi cả `/prepare` và `/start` sẽ chạy 2 lần cùng một kế hoạch |
| F7-01 | AI service (Python) | Thấp | `transcript()` trả cả seed chưa tới lượt (phòng thủ) |

---

## 1. F1 — Phiên phỏng vấn MOCK / KNOWLEDGE

### F1-01 (Cao) Mọi câu trắc nghiệm có đáp án đúng là option 0

- **Bằng chứng**: `InterviewAiEngine.generateMockQuestions` gọi `QuizQuestion.of(câu, options, 0)` ở cả 4 nhánh
  (`src/main/java/com/aiinterview/platform/service/ai/InterviewAiEngine.java:43`, `:48`, `:63`, `:70`) và
  `generateKnowledgeQuestions` cũng vậy (`:99`, `:106`).
- **Chấm điểm**: `MockInterviewServiceImpl.submitAnswer` so `selectedIndex == quizQuestion.getCorrectOptionIndex()`
  (`src/main/java/com/aiinterview/platform/service/interview/impl/MockInterviewServiceImpl.java:178`).
- **Tác động**: chọn option 0 cho **mọi** câu ⇒ mỗi câu 100 điểm ⇒ `finish` trả `overallScore = 100`
  (`MockInterviewServiceImpl.java:262-269`). Bài "đánh giá năng lực" của MOCK/KNOWLEDGE hiện không đo được gì;
  ai biết điều này cũng đạt điểm tuyệt đối.
- **Cách sửa** (chọn 1):
  1. Viết lại `InterviewAiEngine` để gọi AI service (`app/llm.py`) sinh MCQ có đáp án + distractor thật, rồi xáo vị trí
     đáp án đúng (không cố định 0).
  2. Nếu chưa gọi AI: giữ template nhưng (a) xáo `correctOptionIndex` theo `seed = hash(questionText)`, (b) ít nhất 2
     distractor phải cùng miền kiến thức của skill, không dùng "Microsoft Word"/"Gõ bàn phím".
- **Kiểm chứng sau khi sửa**: test mới khẳng định tập `correctOptionIndex` của 5 câu sinh ra không phải toàn 0, và
  chọn "A" không còn cho điểm 100 ở mọi câu.

### F1-02 (Cao) Câu hỏi MOCK/KNOWLEDGE là template cứng

- **Bằng chứng**: `InterviewAiEngine.java:41-53` sinh "Kỹ năng nào sau đây là yêu cầu chính của vị trí X?" với
  lựa chọn `[skill, "Microsoft Word", "Excel cơ bản", "Gõ bàn phím"]`; `:69-74` lặp lại **cùng một câu** để đủ số
  lượng; KNOWLEDGE dùng 6 mẫu cố định `:82-97` và lặp `:104-108`.
- **Tác động**: buổi 10 câu có thể chứa 2–3 câu trùng nhau; câu không liên quan nội dung JD; người dùng thấy rõ
  chất lượng thấp và không học được gì.
- **Cách sửa**: coi đây là phần "đánh giá" chuyển sang bank (câu ESSAY → sinh MCQ tại thời điểm chấm) hoặc gọi
  `POST /mock-interviews/prepare` + AI service để lấy câu thật. Tối thiểu: chặn trùng câu trong một phiên.

---

## 2. F2 — Nối bộ câu nền vào phiên AVATAR

### F2-01 (Cao) Câu nền dài hơn 2000 ký tự làm start trả 500

- **Bằng chứng**: bank lưu `question.question_text` kiểu `TEXT`
  (`src/main/java/com/aiinterview/platform/model/entity/Question.java:53`), nhưng bản ghi vào phiên dùng
  `QuizQuestion.question` với `@Column(length = 2000)`
  (`src/main/java/com/aiinterview/platform/model/entity/QuizQuestion.java:27-28`).
  `seedQuestions` copy nguyên văn: `QuizQuestion.of(seed.getQuestionText(), List.of(), 0)`
  (`src/main/java/com/aiinterview/platform/service/interview/impl/MockInterviewServiceImpl.java:121-123`).
- **Tác động**: `sessionRepository.save` trong `TransactionTemplate` vi phạm độ dài cột ⇒
  `DataIntegrityViolationException` ⇒ 500. Lỗi **tất định**: mọi lần start với JD đó đều hỏng, không phải lỗi tạm
  thời. Ngoài ra FE relay câu đó sang `/answer` cũng bị `@Size(max = 2000)` chặn
  (`src/main/java/com/aiinterview/platform/model/dto/request/SubmitAnswerRequest.java:15`).
- **Cách sửa**: chuẩn hoá trước khi map — cắt về 2000 (`text.length() > 2000 ? text.substring(0, 2000) : text`)
  hoặc bỏ câu quá dài và ghi log `warn`; đồng thời thêm kiểm tra độ dài ở `InterviewSeedServiceImpl` để `/prepare`
  và `/start` cùng một luật.
- **Kiểm chứng sau khi sửa**: unit test với seed 2001 ký tự → phiên vẫn mở, `questions[0].length() == 2000`.

### F2-02 (Cao) Không có `language` ⇒ phiên avatar luôn dùng cell `en`

- **Bằng chứng**: `seedQuestions` dựng `PrepareInterviewRequest` chỉ set `jobId`, `questionCount`, `style`
  (`MockInterviewServiceImpl.java:116-119`); `StartInterviewRequest` không có field `language`
  (`src/main/java/com/aiinterview/platform/model/dto/request/StartInterviewRequest.java:16-30`). Do đó
  `InterviewSeedServiceImpl.prepare` rơi về `interview.question-language` = `en`
  (`src/main/java/com/aiinterview/platform/service/interview/impl/InterviewSeedServiceImpl.java:67`).
- **Tác động**: JD tiếng Việt vẫn nhận câu tiếng Anh. Tệ hơn: `acquireForInterview` tìm **đúng cell** theo language
  (`src/main/java/com/aiinterview/platform/service/interview/impl/QuestionBankServiceImpl.java:140-146`), nên cell
  `vi` đã có bộ vẫn bị coi là trống ở cell `en` ⇒ sinh thêm một bộ INTERVIEW tiếng Anh (tốn AI + bank loãng).
- **Cách sửa**: thêm `String language` (optional) vào `StartInterviewRequest`, set vào `PrepareInterviewRequest`;
  xoá dòng `interview.question-language` khỏi đường avatar hoặc coi nó chỉ là default. Test: JD có bank `vi` +
  start với `language=vi` → mọi seed lấy từ bộ `vi`, không gọi AI sinh bộ mới.

### F2-03 (Trung bình) Trần lượt AVATAR cố định 40, không theo số câu nền

- **Bằng chứng**: `submitAvatarTurn` chỉ chặn `index >= MAX_AVATAR_TURNS`
  (`MockInterviewServiceImpl.java:225-227`), trong khi phiên có thể chỉ có 3 câu nền
  (`session.getQuestions().size() == 3`).
- **Tác động**: client lỗi (hoặc cố ý) gửi `questionIndex` 3..39 vẫn ghi được ⇒ `interview_answers` có câu không
  nằm trong đề; `AvatarReportEvaluator` chấm cả những lượt đó; `getResult` trả `totalQuestions = 3` nhưng
  `transcript` có 4+ dòng ⇒ dữ liệu mâu thuẫn.
- **Cách sửa**: `int cap = session.getQuestions().isEmpty() ? MAX_AVATAR_TURNS
  : Math.min(MAX_AVATAR_TURNS, session.getQuestions().size());` và dùng `cap` thay cho hằng số ở dòng 225.

### F2-04 (Trung bình) `seedQuestions` nuốt mọi `RuntimeException`, log thiếu stack trace

- **Bằng chứng**: `catch (RuntimeException e) { log.warn("... {}", e.getMessage()); return List.of(); }`
  (`MockInterviewServiceImpl.java:127-131`).
- **Tác động**: lỗi thật (LazyInitialization, lỗi DB, lỗi mapping DTO) bị biến thành "bank không có câu"; khi
  production trả `questions: []` sẽ không có manh mối để điều tra.
- **Cách sửa**: `log.warn("Không lấy được câu nền cho JD {} ({}): {}", jobId, style, e.getMessage(), e)`; chỉ nuốt
  `BadRequestException`/`AIServiceException` (phần phụ trợ), còn `ResourceNotFoundException`/lỗi hệ thống để ném tiếp.

### F2-05 (Thấp) `question_count` trong DB không khớp số câu thật

- **Bằng chứng**: `session.setQuestionCount(request.getQuestionCount())` giữ số user xin
  (`MockInterviewServiceImpl.java:83`), còn response tính lại thành `questions.size()`
  (`src/main/java/com/aiinterview/platform/model/dto/response/InterviewSessionResponse.java:35-41`).
- **Tác động**: hiện chưa ai đọc `interview_sessions.question_count` ngoài entity nên chưa gây lỗi hiển thị; nhưng
  dashboard/thống kê sau này sẽ lệch (buổi "5 câu" thực tế hỏi 3).
- **Cách sửa**: sau khi có seed, `session.setQuestionCount(seeds.isEmpty() ? request.getQuestionCount() : seeds.size())`.

---

## 3. F3 — Gom câu nền (`InterviewSeedServiceImpl`) và cắt câu (`InterviewQuestionPlanner`)

### F3-01 (Trung bình) Thứ tự câu bị nhóm theo archetype

- **Bằng chứng**: `trim` duyệt `for (QuestionArchetype archetype : QuestionArchetype.values())` rồi mới nối câu
  theo archetype đó (`src/main/java/com/aiinterview/platform/service/interview/InterviewQuestionPlanner.java:110-133`).
- **Tác động**: buổi BALANCED hỏi lần lượt DEFINITION → COMPARISON → APPLICATION → DEBUGGING → TRADE_OFF → SCENARIO,
  và nhảy skill giữa các nhóm; không giống một buổi phỏng vấn thật, câu dễ dồn lên đầu.
- **Cách sửa**: sau khi `picked` đủ, sắp xếp lại theo thứ tự xuất hiện trong `candidates` (giữ map
  `IdentityHashMap<Question, Integer>` index gốc), hoặc trộn round-robin theo skill. Test: 2 skill × 2 archetype →
  thứ tự phải xen kẽ, không gom nhóm.

### F3-02 (Thấp) Dedupe chỉ theo `question.id`

- **Bằng chứng**: `if (question.getId() == null || seenQuestionIds.add(question.getId()))`
  (`src/main/java/com/aiinterview/platform/service/interview/impl/InterviewSeedServiceImpl.java:82-87`).
- **Tác động**: `content_key` chỉ unique trong phạm vi `skill_key`, nên cùng một câu chữ có thể tồn tại ở 2 skill ⇒
  một buổi phỏng vấn có 2 câu giống nhau.
- **Cách sửa**: thêm `Set<String>` chuẩn hoá text (lowercase + bỏ dấu câu, tái dùng `QuestionContentKey` nếu có) và
  loại trùng theo cả id và text.

### F3-03 (Thấp) `toSeed` đọc quan hệ lazy trên entity đã detached

- **Bằng chứng**: `question.getSet() == null ? null : question.getSet().getId()`
  (`InterviewSeedServiceImpl.java:117-118`), trong khi `prepare` **không** có `@Transactional` và
  `Question.set` là `FetchType.LAZY` (`src/main/java/com/aiinterview/platform/model/entity/Question.java:38-40`).
- **Tác động**: hôm nay chạy đúng vì `getId()` trên proxy không khởi tạo lazy. Nhưng chỉ cần ai đổi sang
  `question.getSet().getSetName()` hoặc đổi fetch type là `LazyInitializationException` (vì `open-in-view: false`).
- **Cách sửa**: hoặc thêm `@Transactional(readOnly = true)` cho `prepare` **chỉ khi** không còn đường gọi AI bên
  trong (hiện có), hoặc bỏ hẳn `setId` khỏi seed response / lấy `setId` từ `InterviewAcquisition.setIds()`.

---

## 4. F4 — Ngân hàng câu hỏi

### F4-01 (Trung bình) `createSet` ghi 3 bảng không có transaction

- **Bằng chứng**: `createSet` gọi `questionSetService.generate(ctx)` (không ghi DB), rồi lần lượt
  `skillSubtopicRepository.save`, `questionSetRepository.save`, `questionRepository.saveAll`
  (`src/main/java/com/aiinterview/platform/service/interview/impl/QuestionBankServiceImpl.java:263-282`). Không có
  `@Transactional` ở method này và caller cũng không bọc (`acquireForInterview` → `generateInterviewSet`, `:181-193`).
- **Tác động**: khi `saveAll` ném `DataIntegrityViolationException` (va chạm `(skill_key, content_key)`), subtopic và
  `question_set` rỗng **đã commit** ⇒ còn rác trong DB, theme đó bị `existingThemes` tính là "đã dùng", lần sinh sau
  bị ép đổi theme. Bộ rỗng không bị `usableSetCount` đếm nên không chặn trần → rác tích luỹ lâu dài.
- **Cách sửa**: giữ `generate` (có thể gọi AI) **ngoài** transaction, sau đó bọc 3 lệnh save trong
  `TransactionTemplate` để hoặc tất cả cùng vào, hoặc rollback sạch.

### F4-02 (Thấp) N+1 khi chọn bộ trong cell

- **Bằng chứng**: `firstWithQuestions` gọi `servableQuestions(set.getId())` cho **từng** set
  (`QuestionBankServiceImpl.java:171-178`), rồi `acquireForInterview` gọi lại `servableQuestions` cho bộ thắng
  (`:149`). Mỗi lời gọi đọc toàn bộ cột của mọi câu trong set.
- **Tác động**: tối đa 8 set/cell × 4 skill mỗi lần `prepare` ⇒ ~32 lượt query nặng; chưa đau với dữ liệu đồ án
  nhưng dễ thành điểm chậm khi cell đầy.
- **Cách sửa**: query 1 lần `countBySetIdAndReviewStatusNot(REJECTED)` cho cả danh sách set (hoặc
  `findBySetIdInAndReviewStatusNot`), cache trong biến local cho vòng lặp.

---

## 5. F5 — Kết quả và báo cáo phiên

### F5-01 (Trung bình) AVATAR không `style`: `questionCount` và `totalQuestions` mâu thuẫn

- **Bằng chứng**: `getResult` đặt `.totalQuestions(session.getQuestions().size())`
  (`MockInterviewServiceImpl.java:488`); phiên avatar không seed có `questions` rỗng ⇒ `totalQuestions = 0`, trong
  khi `InterviewSessionResponse.from` fallback `questionCount` = 5 của request
  (`InterviewSessionResponse.java:35-41`).
- **Tác động**: cùng một payload có `questionCount: 5` và `totalQuestions: 0`; FE hiển thị "0/5 câu" hoặc chia 0.
- **Cách sửa**: `.totalQuestions(session.getQuestions().isEmpty() ? session.getQuestionCount()
  : session.getQuestions().size())`, và cân nhắc `correctCount` cho AVATAR (hiện đếm `score >= 100`, không có nghĩa
  với thang nhận xét 0..100 của avatar).

### F5-02 (Trung bình) `answeredCount` tính cả bản nháp STT

- **Bằng chứng**: `getResult` truyền `answers.size()` (`MockInterviewServiceImpl.java:485`),
  `getMySessions` cũng `answers.size()` (`:501-502`), trong khi `InterviewAnswer.confirmedAt` mới là dấu hiệu đã chốt.
- **Tác động**: AVATAR ghi nháp (`confirm=false`) đã bị tính "đã trả lời 1 câu" ở danh sách phiên; tiến độ hiển thị
  sai và người dùng tưởng đã chốt.
- **Cách sửa**: thêm `long countBySessionAndConfirmedAtIsNotNull(InterviewSession session)`; với AVATAR dùng count
  này, MOCK/KNOWLEDGE giữ nguyên.

---

## 6. F6 — Hợp đồng API / DTO

### F6-01 (Trung bình) `PrepareInterviewRequest.language` không validate

- **Bằng chứng**: field khai báo trần trụi
  (`src/main/java/com/aiinterview/platform/model/dto/request/PrepareInterviewRequest.java:25-26`); giá trị được
  `trim().toLowerCase()` rồi dùng trực tiếp làm khoá cell (`QuestionBankServiceImpl.java:361-366`).
- **Tác động**: giá trị rác tạo cell rác + có thể sinh bộ mới; chuỗi quá dài có thể vượt độ dài cột
  `question_set.language` ⇒ 500 ở bước insert.
- **Cách sửa**: `@Size(max = 10)` + `@Pattern(regexp = "^[A-Za-z]{2}(-[A-Za-z]{2,4})?$")` (hoặc whitelist
  `en|vi`), áp dụng cả khi thêm `language` cho `StartInterviewRequest` (F2-02).

### F6-02 (Thấp) Gọi cả `/prepare` rồi `/start` sẽ chạy 2 lần cùng một kế hoạch

- **Bằng chứng**: `POST /prepare` (`MockInterviewController.java:47-54`) và `POST /` với `style`
  (`MockInterviewServiceImpl.java:112-132`) đều gọi `interviewSeedService.prepare`.
- **Tác động**: không sai dữ liệu (lần 2 trúng bộ đã có), nhưng tốn 2 lượt query sâu + log trùng; nếu lần đầu vừa
  sinh bộ thì lần hai vẫn phải quét lại cell.
- **Cách sửa**: chốt một đường cho FE (khuyến nghị dùng `/start` với `style` để một call trả bộ câu + tạo phiên),
  hoặc cho `/start` nhận `seedQuestionIds[]` khi FE đã gọi `/prepare` để bỏ bước chọn lại.
- **Lưu ý hợp đồng**: `style` là enum, Jackson phân biệt hoa/thường ⇒ FE phải gửi `BALANCED`/`TECHNICAL`/
  `PROBLEM_SOLVING`; muốn nhận lowercase thì bật `ACCEPT_CASE_INSENSITIVE_ENUMS`.

---

## 7. F7 — AI service (Python)

### F7-01 (Thấp) `transcript()` trả cả seed chưa tới lượt

- **Bằng chứng**: `Session.transcript()` duyệt toàn bộ `session.questions`
  (`app/sessions.py:52-59`), trong khi `store.create` nạp **tất cả** seed nhận được (`app/sessions.py:67-77`), còn
  `cap = min(cap, len(seeds))` chỉ chặn số lượt (`app/main.py:132-145`).
- **Tác động**: hiện BE luôn cắt seed theo `questionCount` nên `len(seeds) <= cap`, chưa xảy ra. Nếu sau này BE đổi
  (gửi nhiều seed hơn `questionCount`) thì `/transcript` sẽ trả câu chưa được hỏi với `answerText: null`.
- **Cách sửa**: trong `transcript()` chỉ lặp `range(min(len(questions), max_turns))`, hoặc lưu riêng
  `seeded_questions` và cắt theo `max_turns` khi nạp.

---

## 8. Thứ tự sửa đề xuất

| Đợt | Việc | Vì sao trước |
|---|---|---|
| 1 | F2-01, F2-02, F2-04 | Đang chặn/ làm sai luồng mới nhất (start 500, sai ngôn ngữ, khó điều tra) |
| 2 | F1-01, F1-02 | Quyết định chất lượng "đánh giá" — cần chốt hướng (AI hay bank) trước khi làm FE |
| 3 | F2-03, F5-01, F5-02 | Sửa dữ liệu trả về/ghi nhận, không đổi hợp đồng |
| 4 | F3-01, F4-01, F4-02 | Chất lượng buổi phỏng vấn + vệ sinh DB |
| 5 | F6-01, F6-02, F3-02, F3-03, F2-05, F7-01 | Phòng thủ, dọn dẹp |

Ghi chú: các mục **đã biết và chấp nhận** (không tính là lỗi mới) — interview không ghi `user_set_usage`/không
rotation, `app/interview_prompt.py` chưa có, MOCK dùng `correct_option_index` NOT NULL nên không tái dùng câu ESSAY
của bank — đã nằm trong `spec/known-gaps.md`.
