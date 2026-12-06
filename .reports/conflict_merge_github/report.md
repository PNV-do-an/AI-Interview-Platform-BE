# Merge conflict report: origin/dev → feature/ai-credit-metering

- Type: merge-conflict
- Branch nguồn: feature/ai-credit-metering (HEAD 89eba52)
- Branch đích: origin/dev (dd3405a)
- Merge commit: a54af76 (2 parent: 89eba52 + dd3405a)
- Date: 2026-12-06
- Status: Resolved, build + test pass

## 1. Bối cảnh

Feature branch sống dài (43 commit), merge `origin/dev` vào rất muộn nên hai bên đã sửa
cùng file, cùng method. Quy mô merge: 87 file thay đổi (8207 insertions / 604 deletions),
trong đó **6 file conflict** (~7%).

Điểm quan trọng: toàn bộ 6 file đều là **"both modified"** — hai bên cùng sửa một vùng,
**không phải khai báo trùng method** như tên trạng thái dễ gây hiểu nhầm.

Hai trục thay đổi độc lập:

| Trục | Đến từ | Nội dung |
|---|---|---|
| A. AI credit metering | HEAD (feature/ai-credit-metering) | `AiExecutionTemplate`, `AiExecutionResult`, `AiCreditHeaders`, bỏ `@Transactional` quanh AI, tách `CvPersistService` |
| B. CV target position + study program | origin/dev | tham số `targetPositionId`, `resolveTargetPosition`, `attachTargetPosition`, `generateSet`, `buildProgramSummaryPrompt` |

## 2. Tổng hợp 6 file conflict

| # | File | Nguyên nhân conflict | Cách sửa thực tế |
|---|---|---|---|
| 1 | `service/document/CvService.java` | HEAD đổi kiểu trả về `CvParseResponse` → `AiExecutionResult<CvParseResponse>`; dev thêm tham số `Long targetPositionId` | Giữ kiểu trả về HEAD + tham số dev: `AiExecutionResult<CvParseResponse> uploadCv(MultipartFile, User, Long targetPositionId)`. File working tree đã hết marker nhưng index còn stage 1/2/3 → `git add` |
| 2 | `service/document/impl/CvServiceImpl.java` | Cùng lúc: HEAD bỏ `openAiClient`/`persistParsed`, thêm `aiExecutionTemplate`; dev thêm `resolveTargetPosition`, `attachTargetPosition`, `positionMismatchMinGap` | Gộp theo quy tắc "kiểu trả về của HEAD, tham số của dev"; xoá `persistParsed` + `replaceSkills` của dev; đẩy `targetPositionId/Title` xuống `CvPersistService`; giữ nguyên không `@Transactional` (AC-RESERVE-05 / INV-7) |
| 3 | `controller/document/CvController.java` | HEAD: `AiExecutionResult` + `AiCreditHeaders.apply(response, result)`; dev: thêm `@RequestParam targetPositionId` | Giữ cả hai: thêm `HttpServletResponse`, nhận `targetPositionId`, trả `result.getValue()` |
| 4 | `common/exception/GlobalExceptionHandler.java` | HEAD thêm nguyên block handler AI credit (402/429/503/502/400 + `aiErrorDetails`); dev thêm `handleConflict` (409) cho `ConflictException` | Giữ cả hai block; vùng chung là helper `error(...)` bị cắt giữa chừng nên dòng `=======` được dùng để đóng `error(...)` |
| 5 | `service/interview/impl/AIQuestionServiceImpl.java` | HEAD: `evaluateAnswer` chuyển sang `aiExecutionTemplate.executeJson("STUDY_EVAL_ANSWER")`; dev: thêm `generateSet`, `buildProgramSummaryPrompt`, `parseNextSteps`, `textOrDefault` + dùng `OpenAiClient` | Gộp field block (`MAX_SCORE`, `PASS_SCORE`, template, `openAiClient`, `objectMapper`), thêm import `OpenAiClient`, `evaluateAnswer` dùng `executeJson`, bỏ `}` đóng class sớm để method của dev nằm trong class |
| 6 | `test/.../CvServiceImplTest.java` | HEAD viết lại toàn bộ test cho `AiExecutionTemplate`; dev thêm test target position | Viết lại thành 13 test gộp, wiring `CvPersistService` mới, helper `givenTemplateFinalizes` / `verifyTemplateRan` |

File bị ảnh hưởng gián tiếp (không conflict nhưng phải sửa để hợp nhất):
`CvPersistService.persistParsedCv` nhận thêm `Long targetPositionId, String targetPositionTitle`;
`AIQuestionServiceImplTest` đổi constructor 3 tham số `(aiExecutionTemplate, openAiClient, objectMapper)`.

## 3. Nguyên nhân gốc (root cause)

1. **Branch sống quá lâu**: 43 commit trước khi sync dev lần đầu → hai bên sửa cùng seam.
2. **Signature churn ở HEAD**: đổi kiểu trả về sang `AiExecutionResult` trong khi dev cùng lúc thêm tham số. Bất kỳ ai đổi chữ ký method công khai đều tạo conflict ở mọi nơi gọi nó.
3. **File trung tâm**: `CvServiceImpl`, `AIQuestionServiceImpl`, `GlobalExceptionHandler`, test của service — ai cũng phải chạm, xác suất conflict gần 100%.
4. **Viết lại toàn bộ file test** (HEAD) vs thêm test (dev) → Git không thể auto-merge.
5. **Khác biệt không liên quan nghiệp vụ** (newline cuối file, reformat) làm diff nhiễu, dễ che conflict thật.

## 4. Có hay xảy ra không?

Rất thường gặp, đây là dạng phổ biến nhất khi làm feature branch dài:

- 6/87 file conflict (~7%) ở lần sync đầu tiên sau 43 commit — mức trung bình.
- Tỉ lệ conflict tăng phi tuyến theo thời gian sống branch: sync mỗi ngày ~1-2 file; để 1-2 tuần → 6-10 file và phải resolve bằng tay nhiều logic.
- Nhóm file luôn conflict: service impl có AI call, exception handler, test của service, controller vừa đổi response type vừa thêm param.

## 5. Cách hạn chế

**Quy trình**
1. Sync dev định kỳ: `git fetch origin && git merge origin/dev` mỗi 1-2 ngày (hoặc mỗi ~10 commit). Conflict nhỏ, dễ đọc, resolve đúng hơn nhiều.
2. Chia commit nhỏ theo logical unit; tránh commit "rewrite".
3. Không rewrite toàn bộ file test — thêm test mới hoặc sửa cục bộ.
4. Đổi chữ ký/kiểu trả về thì merge dev ngay trong cùng ngày; nếu được, đổi theo 2 bước (thêm overload mới → migrate caller → xoá cái cũ).
5. Giữ seam ổn định: controller chịu `AiCreditHeaders`, service chỉ nhận tham số nghiệp vụ, DB write nằm trong `*PersistService` → hai trục thay đổi ít chạm nhau.
6. Bật `git config rerere.enabled true` để Git nhớ cách resolve, lần sau tự áp lại.
7. Format chung + giữ newline cuối file (`.gitattributes`, IDE "Ensure line feed at file end") để diff không nhiễu.

**Khi đang resolve**
8. Đọc 2 phía trước khi sửa: `git log --oneline origin/dev..HEAD -- <file>` và `git log --oneline HEAD..origin/dev -- <file>`; so sánh `git diff :2:<file> :3:<file>`.
9. Resolve theo quy tắc nghiệp vụ, không theo "Accept Left/Right": kiểu trả về mới + tham số mới, giữ cả hai block chức năng.
10. Bắt buộc verify sau mỗi file: `grep -nE '^(<<<<<<<|=======|>>>>>>>)' <file>`, build (`scripts/testcheck/rebuild-main.ps1`), chạy test liên quan, rồi `git add`.
11. Kiểm tra `git diff` trước khi commit: quick-fix của IDE có thể sửa file ngoài phạm vi (xem mục 6).

## 6. Sự cố thực tế gặp trong phiên này

| Sự cố | Nguyên nhân | Cách xử lý |
|---|---|---|
| IDE báo "Compact source files are not supported at language level '17'" ở 2 handler cuối file | Merge tool buffer cũ còn `}` đóng class sớm → 2 method bị parse như top-level (feature JDK 25) | Reload/đóng merge session; **không** chọn "Set language level to 25"; kiểm tra `{`/`}` cân bằng và dòng đóng class |
| `Ctrl+Alt+Y` không có tác dụng | Buffer của cửa sổ Merge Revisions thuộc session merge, không sync từ đĩa | "Discard Changes and Cancel Merge" (bản resolve đã stage trong git index nên an toàn), **không bấm Apply** |
| `pom.xml` bị đổi `<source>25</source>/<target>25</target>` | Quick-fix "language level 25" | `git checkout -- pom.xml` để lấy lại 17/17 từ index; project build bằng JDK 17 |
| Tool edit không thay được dòng `=======` | Chuỗi đó là separator của chính tool | Strip marker bằng PowerShell: `[IO.File]::ReadAllText` + regex `(?m)^(<<<<<<<|=======|>>>>>>>).*$` rồi `WriteAllText` UTF8 no-BOM |
| 3 test `CvServiceImplTest` fail NPE | Mock đúng 4-arg `execute(...)` nhưng impl gọi overload 5-arg có `AiSuccessFinalizer` → mock trả `null` | Stub overload 5-arg với `ArgumentMatchers.<AiSuccessFinalizer<CvParseResponse>>any()` + `thenAnswer` gọi `finalizeSuccess` |
| `git commit` sau merge báo "nothing added to commit" | `git merge feature` trên dev là **fast-forward** | Không cần commit; fast-forward đã là kết quả merge. Chỉ cần `git push` |
| `docker-compose.yml` xuất hiện trong diff | Mất newline cuối file | `git checkout -- docker-compose.yml` |

## 7. Kết quả kiểm chứng

| Hạng mục | Kết quả |
|---|---|
| Marker còn sót trong `src/**` | 0 |
| `git diff --diff-filter=U` | rỗng (0 unmerged) |
| Build `rebuild-main.ps1` (JDK 17) | Pass, class `major version 61` |
| `CvServiceImplTest` | 13/13 pass |
| `AIQuestionServiceImplTest` | 3/3 pass |
| `pom.xml` sau merge | `source/target = 17` |
| Merge commit | `a54af76` (89eba52 + dd3405a), dev fast-forward tới `a54af76` |

## 8. Checklist cho lần merge sau

- [ ] `git fetch origin` trước khi bắt đầu, xem `git log --oneline HEAD..origin/dev --stat` để biết phạm vi.
- [ ] Sync dev sớm (≤ 2 ngày / ≤ 10 commit), không để branch "nợ" merge.
- [ ] Resolve theo nghiệp vụ: giữ cả hai feature, không Accept Left/Right máy móc.
- [ ] `grep` marker + build + test trước khi `git add` từng file.
- [ ] `git diff` toàn bộ trước commit, đặc biệt `pom.xml`, `application.yml`, `docker-compose.yml`.
- [ ] Không dùng quick-fix IDE đổi language level / SDK khi chưa xác nhận nó khớp `pom.xml`.
- [ ] Push cả feature branch và dev sau khi merge (fast-forward).

## 9. Lệnh hữu ích

```bash
# Xem ai đổi gì ở mỗi phía
git log --oneline origin/dev..HEAD -- <file>
git log --oneline HEAD..origin/dev -- <file>

# So sánh 3 phiên bản của file conflict
git show :1:<file>   # base
git show :2:<file>   # ours (HEAD)
git show :3:<file>   # theirs (origin/dev)

# Tìm marker còn sót
grep -rnE '^(<<<<<<<|=======|>>>>>>>)' src

# Bỏ staging của 1 file để resolve lại
git checkout -m -- <file>

# Nhớ cách resolve cho lần sau
git config rerere.enabled true
```
