# AI Live voice interview (Gemini Live)

- Type: feature
- Scope: Full-stack
- Repo: AI-Interview-Platform-BE + AI-Interview-Platform-FE
- Branch: `feature/ai-live-voice-interview`
- Slug: `ai-live-voice-interview`
- Date: 2026-12-14
- Status: Done — Live API đã smoke-test thật với `gemini-4-live`; chưa bấm thử toàn bộ UI trong browser

## 1. Requirement

"Đổi lại phương thức phỏng vấn bằng call AI theo quy trình như ảnh": Uploaded CV → Gemini CV Analysis → Extract Skills and Experience → Create Interview Context → Gemini 3.1 Flash Live → Real-time Voice Interview → AI Interview Report.

Chốt với user: `AI_LIVE` thay riêng mode `AVATAR`; giữ `MOCK`/`KNOWLEDGE`; FE nối Gemini Live trực tiếp bằng ephemeral token; báo cáo gồm 5 tiêu chí rubric + nội dung AI; bắt buộc CV mới nhất; tiếng Việt.

## 2. Acceptance Criteria

Chi tiết: `.reports/features/ai-live-voice-interview/acceptance-criteria.md`.

| # | Acceptance Criterion | Status | Notes |
|---|---|---|---|
| AC1 | Mở phiên AI_LIVE từ CV mới nhất + JD; 400 khi chưa có CV | Done | `MockInterviewServiceImpl.persistNewSession` |
| AC2 | Dựng `InterviewContext` từ CV + JD, lưu `context_json` | Done | `InterviewContextService`, fallback khi JSON hỏng |
| AC3 | Endpoint mint ephemeral token an toàn, có rate limit | Done | `POST /{id}/live-token`, `GeminiLiveTokenService`, `AiRateLimiter` |
| AC4 | Phỏng vấn thoại realtime, barge-in, tắt micro | Done | Đã smoke-test Live API thật qua WebSocket (`gemini-4-live`): token OK → setupComplete → AI trả lời tiếng Việt + 13 audio chunks |
| AC5 | Relay transcript từng lượt, upsert theo questionIndex | Done | Dùng lại `submitAvatarTurn` |
| AC6 | Kết thúc → báo cáo AI 5 chiều + fallback tất định | Done | `AiLiveReportService` + `AvatarReportEvaluator` fallback |
| AC7 | Trang kết quả hiển thị báo cáo cho AI_LIVE | Done | `MockInterviewResultPage` dùng chung luồng voice |
| AC8 | Hub thay card Video Call bằng AI Live, chặn khi chưa có CV | Done | `MockInterviewsPage`, giữ phiên AVATAR cũ |
| AC9 | Cấu hình env/compose | Done | Root + BE `.env.example`, 3 compose files |

## 3. Design (FE scope)

- UX/UI: `AI-Interview-Platform-FE/.reports/features/ai-live-voice-interview/ux-ui.md`
- Visual design: `AI-Interview-Platform-FE/.reports/features/ai-live-voice-interview/design.md`
- Key decisions: voice-call UI thuần (không video avatar) đúng phạm vi mode mới; transcript 2 cột; dùng token/primitive sẵn có của repo.

## 4. Implementation Summary

**Backend**
- `InterviewMode.AI_LIVE` (giữ `AVATAR` cho dữ liệu cũ), `InterviewSession.cvId/contextJson`.
- Migration `V17__ai_live_interview.sql`: mở rộng enum mode, thêm `cv_id` + FK/index, `context_json`.
- `InterviewContextService`: bước 2–4 tất định từ `user_cv` + JD (không gọi AI nên mở phiên không phụ thuộc key), sinh system instruction tiếng Việt.
- `GeminiLiveTokenService`: mint ephemeral token qua `POST /v1beta/auth_tokens`, khoá setup (model, voice, system instruction, transcript) vào token; trả URL `BidiGenerateContentConstrained` + setup cho FE.
- `AiLiveReportService`: bước 7, dùng feature metering `AI_INTERVIEW_EVALUATE`, parse JSON strict (5 chiều 0..100 + strengths/improvements/answers).
- `MockInterviewServiceImpl`: tạo phiên AI_LIVE, mint token, relay lượt, finish sinh báo cáo AI (fallback rubric tất định), transaction ngắn cho phần ghi DB.

**Frontend**
- `geminiLive.service.ts` (WS client), `liveAudio.ts` + `public/live-audio-worklet.js` (PCM16 16k thu / 24k phát), `useGeminiLiveInterview.ts` (điều phối token/WS/audio/relay/timer), `AiLiveInterviewSessionPage.tsx` (phòng gọi).
- Tự nối lại: WS client gửi `sessionResumption: {}` khi mở và `{handle}` khi reconnect; handle lấy từ `sessionResumptionUpdate`; hook tự nối lại tối đa 2 lần rồi mới báo lỗi.
- Tự kết thúc: khi `turnIndex >= session.questionCount`, hook yêu cầu AI nói lời kết; lượt kế tiếp tự gọi `finish`.
- Hub thay card `AVATAR` bằng `AI_LIVE` + kiểm tra CV; session/result/history dùng chung luồng voice.

## 5. File Changes

| Status | File | Description |
|--------|------|-------------|
| A | BE `src/main/resources/db/migration/V17__ai_live_interview.sql` | enum AI_LIVE, cv_id, context_json |
| M | BE `model/enums/InterviewMode.java` | thêm AI_LIVE |
| M | BE `model/entity/InterviewSession.java` | cvId, contextJson |
| M | BE `config/AIConfig.java`, `application.yml` | cấu hình Live API |
| A | BE `model/dto/response/LiveSessionTokenResponse.java` | DTO token |
| A | BE `service/interview/InterviewContext.java` | record context |
| A | BE `service/interview/InterviewContextService.java` | dựng context + system instruction |
| A | BE `service/interview/GeminiLiveTokenService.java` | mint ephemeral token |
| A | BE `service/interview/AiLiveReportService.java` | báo cáo AI cuối buổi |
| M | BE `service/interview/MockInterviewService.java` | mintLiveToken |
| M | BE `service/interview/impl/MockInterviewServiceImpl.java` | luồng AI_LIVE |
| M | BE `controller/interview/MockInterviewController.java` | endpoint live-token |
| M | BE `.env.example`, `docker-compose.yml` | forward GEMINI/AI_LIVE env |
| M | BE test `MockInterviewServiceImplTest.java` | constructor + AI_LIVE start |
| A | BE test `InterviewContextServiceTest.java` | context/instruction/fallback |
| M | root `docker-compose.dev.yml`, `docker-compose.yml`, `.env.example` | env Live API |
| M | FE `models/Interview.model.ts` | mode AI_LIVE, LiveSessionToken |
| M | FE `services/interview.service.ts` | mintLiveToken |
| A | FE `services/geminiLive.service.ts` | WebSocket Live client |
| A | FE `utils/liveAudio.ts` | thu/phát audio |
| A | FE `public/live-audio-worklet.js` | PCM16 resample worklet |
| A | FE `hooks/useGeminiLiveInterview.ts` | orchestration |
| A | FE `views/pages/AiLiveInterviewSessionPage.tsx` | phòng gọi AI Live |
| M | FE `views/pages/MockInterviewSessionPage.tsx` | route AI_LIVE |
| M | FE `views/pages/MockInterviewsPage.tsx` | card AI Live + CV gate |
| M | FE `views/pages/MockInterviewResultPage.tsx` | báo cáo AI_LIVE |
| M | FE `views/pages/MockInterviewHistoryPage.tsx` | nhãn/progress AI_LIVE |
| M | FE `controllers/useMockInterviewController.ts` | giữ lượt cho AI_LIVE |
| A | FE `spec/features/ai-live-voice-interview.md` | spec |
| M | FE `spec/INDEX.md` | wave entry |

## 6. Review Results

- Verdict: Approve (self-review; các subagent reviewer không có trong môi trường chạy)
- Findings đã sửa trong vòng review:
  - High: `buttonClass('soft')` không tồn tại trong `BUTTON_TONE` → đổi sang `secondary`.
  - High: spread `Uint8Array` lỗi TS2802 với `target: es5` → đổi vòng lặp `fromCharCode`.
  - Medium: nhánh `AVATAR` bị lặp sau khi thêm nhánh conversational → gộp `isConversational(...)`.
  - Medium: gọi AI báo cáo bên trong `@Transactional finish` giữ DB connection → chuyển ghi DB vào `TransactionTemplate`, gọi AI sau.
  - Medium: `AudioContext` có thể suspended sau `await` → `resume()` trước khi dùng.
- Còn lại: không có Critical/High mở.

## 7. Testing Results

### Unit/Build Tests
- BE: `mvn -Dtest="MockInterviewServiceImplTest,InterviewContextServiceTest,InterviewQuestionPlannerTest,InterviewSeedServiceImplTest" test` → **PASS** 24/24 (10 + 3 + 7 + 4), BUILD SUCCESS (chạy trong container `maven:3.9-eclipse-temurin-17` vì máy không có Maven/wrapper jar). Đã chạy lại sau refactor `finish` và đổi tên `V17`.
- FE: `npx tsc --noEmit` → **PASS**; `npm run build` → **PASS** (2 lần, gồm sau khi bổ sung session resumption + tự kết thúc); dev server Docker (`aiinterview-frontend-dev`) → **Compiled successfully, no issues found**.

### API Tests (if applicable)
| Endpoint | Method | Expected | Actual | Result |
|----------|--------|----------|--------|--------|
| Live API smoke (Node WS, không qua UI) | WS | setupComplete → phản hồi voice | setupComplete, output "Chào bạn, bạn tên là gì nhỉ?", 13 audio chunks, close 1000 | **PASS** với `gemini-4-live` |
| `gemini-3.1-flash-live` | WS | model Live | Bị đóng 1008: model không tồn tại/không hỗ trợ bidiGenerateContent | **FAIL** → đã đổi default sang `gemini-4-live` |
| `/api/v1/mock-interviews/{id}/live-token` | POST | 200 token | Chưa chạy qua UI/phiên đăng nhập | Not run |

### Docker Rebuild (required)
- Command: `.\dev.ps1 restart -Build`
- Result: **PASS** sau khi Docker Desktop được mở lại. Backend + frontend images build thành công, stack `aiinterview-db-dev` / `aiinterview-backend-dev` / `aiinterview-frontend-dev` chạy.
- Flyway: DB dev đã áp bản migration dạng ngày trước đó nên `V17` cần `out-of-order` (bật qua `FLYWAY_OUT_OF_ORDER=true` riêng trong `docker-compose.dev.yml`, mặc định production vẫn `false`). Migration được viết idempotent (guard `INFORMATION_SCHEMA` như V13); log xác nhận `Successfully applied 1 migration ... now at version v17` và `Started AiInterviewPlatformApplication in 8.097 seconds`.

## 8. Open Issues / Follow-ups

1. **Model**: ảnh yêu cầu "Gemini 3.1 Flash Live" nhưng key hiện tại không mở model đó; đã kiểm tra `gemini-4-live` chạy được và đặt làm default (`AI_LIVE_MODEL` override được). Khi Google đổi tên model, chỉ cần đổi env.
2. Đã có tự nối lại bằng `sessionResumption` (2 lần) + tự kết thúc khi đủ số câu; đã verify type-check/build và smoke-test Live API, nhưng chưa bấm thử toàn bộ UI trong browser (micro/playback thật).
3. Token mint qua endpoint BE chưa có integration test qua phiên đăng nhập/UI; đã verify cùng protocol bằng smoke test Node.
4. Không log audio/PII; token chỉ giữ trong memory của trang.
5. DB dev từng áp migration bản ngày `2026121401` và một dòng `V17` fail trước khi có bản idempotent; đã dọn 2 dòng history đó trên DB dev. Các môi trường khác chưa bị ảnh hưởng.
6. `GEMINI_API_KEY` đã được dán vào chat khi test → nên thu hồi/tạo key mới sau khi kiểm tra xong.
7. Báo cáo AI dùng feature `AI_INTERVIEW_EVALUATE` (provider/model cấu hình trong DB `ai_feature_config`). Dev hiện đã đổi feature sang `gemini/gemini-flash-lite-latest` + thêm price row tương ứng, `AI_BASE_URL` trỏ Gemini; đã verify `finish` sinh báo cáo AI thật (`rubric=v1-ai-live-2026-12`). Môi trường khác cần cấu hình tương tự, nếu không sẽ dùng rubric tất định.
8. Đã sửa lỗi khi kết thúc phiên (2026-12-16): `finish` gọi `getResult` qua self-invocation nên `@Transactional` của `getResult` không áp → `LazyInitializationException: JobDescription proxy - no Session` (500). Sửa bằng `TransactionTemplate` tường minh; test lại API `finish` → 200, report AI OK. Kèm sửa `OpenAiClient` để nhánh Gemini fallback sang `GEMINI_API_KEY` khi `OPENAI_API_KEY` trống.
