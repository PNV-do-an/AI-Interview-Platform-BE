package com.aiinterview.platform.controller;

import com.aiinterview.platform.model.entity.Application;
import com.aiinterview.platform.model.entity.InterviewSlot;
import com.aiinterview.platform.model.entity.InterviewReport;
import com.aiinterview.platform.model.entity.InterviewSession;
import com.aiinterview.platform.model.entity.JobDescription;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.ApplicationStatus;
import com.aiinterview.platform.model.enums.JobStatus;
import com.aiinterview.platform.model.enums.InterviewMode;
import com.aiinterview.platform.model.enums.InterviewSessionStatus;
import com.aiinterview.platform.model.enums.Role;
import com.aiinterview.platform.model.repository.ApplicationRepository;
import com.aiinterview.platform.model.repository.InterviewAnswerRepository;
import com.aiinterview.platform.model.repository.InterviewReportRepository;
import com.aiinterview.platform.model.repository.InterviewSessionRepository;
import com.aiinterview.platform.model.repository.InterviewSlotRepository;
import com.aiinterview.platform.model.repository.JobDescriptionRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.service.ai.AvatarArchetypeEvaluationService;
import com.aiinterview.platform.service.interview.AIQuestionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Avatar HTTP contract and ownership tests run against MySQL. AIQuestionService is mocked so
 * provider availability cannot make report-state and persistence assertions nondeterministic.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("Spec 012 — phiên AVATAR trên /api/v1/mock-interviews")
class AvatarInterviewApiIntegrationTest {

    private static final String PASSWORD = "password123";

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.mail.test-connection", () -> false);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JobDescriptionRepository jobRepository;
    @Autowired
    private InterviewSessionRepository sessionRepository;
    @Autowired
    private InterviewAnswerRepository answerRepository;
    @Autowired
    private InterviewReportRepository reportRepository;
    @Autowired
    private ApplicationRepository applicationRepository;
    @Autowired
    private InterviewSlotRepository slotRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @MockBean
    private AIQuestionService aiQuestionService;

    private User candidate;
    private User stranger;
    private User employer;
    private User admin;
    private JobDescription job;

    @BeforeEach
    void setUp() {
        reset(aiQuestionService);
        when(aiQuestionService.classifyArchetype(anyString()))
                .thenThrow(new IllegalStateException("AI provider unavailable"));
        reportRepository.deleteAll();
        answerRepository.deleteAll();
        slotRepository.deleteAll();
        applicationRepository.deleteAll();
        sessionRepository.deleteAll();
        jobRepository.deleteAll();
        userRepository.deleteAll();
        jdbcTemplate.update("delete from login_attempts");

        candidate = save("candidate@example.com", "Candidate One", Role.ROLE_USER);
        stranger = save("stranger@example.com", "Stranger Two", Role.ROLE_USER);
        employer = save("employer@example.com", "Employer One", Role.ROLE_INTERVIEWER);
        admin = save("admin@example.com", "Admin User", Role.ROLE_ADMIN);
        job = jobRepository.save(JobDescription.builder()
                .employer(employer).title("Backend Java Developer").companyName("ACME")
                .status(JobStatus.OPEN).build());
    }

    // ==================== 1. start ==========

    @Test
    @DisplayName("01: start AVATAR thiếu jobId thì 400; hợp lệ thì session IN_PROGRESS, questions rỗng")
    void testStartAvatar() throws Exception {
        MvcResult noJob = call(post("/api/v1/mock-interviews", "{\"mode\":\"AVATAR\"}"));
        expect(noJob, 400, "Vui lòng chọn tin tuyển dụng cho phiên phỏng vấn avatar");
        assertEquals(0, count("select count(*) from interview_sessions"), "400 thì không được lưu session");

        MvcResult started = call(post("/api/v1/mock-interviews", startAvatarBody(job.getId())), candidate);
        JsonNode data = read(started).path("data");
        assertEquals(200, started.getResponse().getStatus());
        assertEquals("AVATAR", data.path("mode").asText());
        assertEquals("IN_PROGRESS", data.path("status").asText());
        assertEquals(0, data.path("questions").size(), "BE không sinh câu hỏi trước cho AVATAR");
        assertEquals(0, data.path("currentQuestionIndex").asInt());
        assertEquals(job.getTitle(), data.path("jobTitle").asText());
        assertEquals(0, count("select count(*) from interview_session_questions where session_id = "
                + data.path("id").asLong()), "questions rỗng phải là 0 dòng, không phải [null]");
    }

    // ==================== 2–3. nháp và chốt ==========

    @Test
    @DisplayName("02: ba lần confirm=false cùng lượt chỉ ghi một dòng, currentQuestionIndex vẫn 0")
    void testDraftUpsertKeepsOneRow() throws Exception {
        long id = startAvatar();
        for (int i = 0; i < 3; i++) {
            expect(turn(id, "Câu hỏi " + i, "Bản nháp " + i, false, null), 200, null);
        }
        assertEquals(1, answerCount(id), "nháp phải upsert, không tạo bản sao");
        assertEquals("Bản nháp 2", jdbcTemplate.queryForObject(
                "select answer_text from interview_answers where session_id = ? and question_index = 0",
                String.class, id));
        assertEquals(0, currentQuestionIndex(id));
        assertEquals(0, count("select count(*) from interview_answers where session_id = ? "
                + "and confirmed_at is not null", id), "confirm=false thì chưa chốt");

        JsonNode transcript = read(call(get("/api/v1/mock-interviews/" + id))).path("data").path("transcript");
        assertEquals(1, transcript.size());
        assertEquals(0, transcript.get(0).path("index").asInt());
        assertTrue(transcript.get(0).path("confirmed").isBoolean());
        assertFalse(transcript.get(0).path("confirmed").asBoolean());
        assertEquals("Bản nháp 2", transcript.get(0).path("answerText").asText());
    }

    @Test
    @DisplayName("03: confirm=true sang lượt 1; ghi lại lượt 0 đã chốt thì 400, transcript không đổi")
    void testConfirmAdvancesAndLocksTurn() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);
        assertEquals(1, currentQuestionIndex(id));
        assertEquals(1, answerCount(id));

        MvcResult redo = turn(id, "Câu 0 bản khác", "Trả lời 0 khác", true, 0);
        expect(redo, 400, "Lượt này đã được chốt");
        assertEquals(1, currentQuestionIndex(id), "request bị từ chối không được dịch con trỏ");
        assertEquals(1, answerCount(id), "cũng không được thêm dòng");

        // nháp lại lượt đã chốt cũng bị chặn — ứng viên không đổi được lời đã gửi
        expect(turn(id, "Câu 0", "Sửa âm thầm", false, 0), 400, "Lượt này đã được chốt");

        // lượt hiện tại vẫn ghi bình thường
        expect(turn(id, "Câu 1", "Trả lời 1", true, null), 200, null);
        assertEquals(2, currentQuestionIndex(id));
        assertEquals(2, answerCount(id));

        MvcResult future = turn(id, "Câu 9", "Nhảy trước", true, 9);
        expect(future, 400, "lượt chưa tới");
        assertEquals(2, answerCount(id));
    }

    // ==================== 4. biên độ dài ==========

    @Test
    @DisplayName("04: questionText 2001 ký tự và answerText vượt trần đều 400, không ghi dòng nào")
    void testFieldSizeCeilings() throws Exception {
        long id = startAvatar();
        expect(turn(id, "x".repeat(2001), "Trả lời bình thường", true, null), 400, "Dữ liệu không hợp lệ");
        assertEquals(0, answerCount(id));
        assertEquals(0, currentQuestionIndex(id));

        expect(turn(id, "Câu 0", "a".repeat(10001), true, null), 400, "Dữ liệu không hợp lệ");
        assertEquals(0, answerCount(id));

        // đúng trần thì nhận — chứng minh con số 400 ở trên là do trần, không phải do code sai kiểu
        expect(turn(id, "x".repeat(2000), "a".repeat(10000), true, null), 200, null);
        assertEquals(1, answerCount(id));
    }

    // ==================== 5. questionText vào luồng khác ==========

    @Test
    @DisplayName("05: gửi questionText vào phiên MOCK thì 400, đề bài do BE sinh không đổi được")
    void testQuestionTextRejectedForMockMode() throws Exception {
        long mockId = startSession("{\"mode\":\"MOCK\",\"jobId\":" + job.getId() + ",\"questionCount\":3}");
        MvcResult res = turn(mockId, "Câu hỏi do FE đặt", "Trả lời", true, null);
        expect(res, 400, "Chế độ này không nhận câu hỏi từ client");
        assertEquals(0, answerCount(mockId));
    }

    @Test
    @DisplayName("05b: gửi questionText vào phiên KNOWLEDGE thì 400, trả lời bình thường vẫn được")
    void testQuestionTextRejectedForKnowledgeMode() throws Exception {
        long knowledgeId = startSession("{\"mode\":\"KNOWLEDGE\",\"topic\":\"Java Spring Boot\",\"questionCount\":3}");
        expect(turn(knowledgeId, "Câu hỏi do FE đặt", "Trả lời", true, null), 400,
                "Chế độ này không nhận câu hỏi từ client");
        // đường cũ của MOCK/KNOWLEDGE vẫn chạy y như trước khi có 012
        expect(turn(knowledgeId, null, "Trả lời thường", null, null), 200, null);
        assertEquals(1, answerCount(knowledgeId));
        assertEquals(1, currentQuestionIndex(knowledgeId));
    }

    // ==================== 6 & 10. sở hữu phiên ==========

    @Test
    @DisplayName("06: GET/answer/evaluation trên phiên của ứng viên khác đều 403, không phải 404")
    void testForeignSessionIsForbidden() throws Exception {
        long id = startAvatar();
        expect(call(get("/api/v1/mock-interviews/" + id), stranger), 403,
                "Bạn không có quyền truy cập phiên phỏng vấn này");
        expect(turn(id, "Câu 0", "Trả lời", true, null, stranger), 403,
                "Bạn không có quyền truy cập phiên phỏng vấn này");
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation", evaluationBody(goodRubric())), stranger),
                403, "Bạn không có quyền truy cập phiên phỏng vấn này");
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), stranger), 403,
                "Bạn không có quyền truy cập phiên phỏng vấn này");
        assertEquals(0, answerCount(id), "request bị chặn không được ghi gì");
        assertEquals("IN_PROGRESS", sessionRepository.findById(id).orElseThrow().getStatus().name());
    }

    @Test
    @DisplayName("10: INTERVIEWER/ADMIN và ứng viên khác đều không đọc được report (chỉ chính chủ)")
    void testReportIsOwnerOnly() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);
        expect(call(get("/api/v1/mock-interviews/" + id + "/report"), employer), 403, null);
        expect(call(get("/api/v1/mock-interviews/" + id + "/report"), admin), 403, null);
        expect(call(get("/api/v1/mock-interviews/" + id + "/report"), stranger), 403,
                "Bạn không có quyền truy cập phiên phỏng vấn này");
        // chính chủ đọc được
        JsonNode report = read(call(get("/api/v1/mock-interviews/" + id + "/report"), candidate)).path("data");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, report.path("rubricVersion").asText());
        assertTrue(report.path("overallScore").isNull(), "AI lỗi thì report không được tự gán điểm");
    }

    @Test
    @DisplayName("GET /my/competencies lấy rubric đã lưu của đúng ứng viên")
    void testMyCompetencyScoresUseOwnedCompletedReports() throws Exception {
        persistReport(candidate, 90, 70, 80, 60);
        persistReport(candidate, 80, 90, 70, 80);
        persistReport(stranger, 0, 0, 0, 0);
        User noDataCandidate = save("no-data@example.com", "No Data", Role.ROLE_USER);

        JsonNode scores = read(call(get("/api/v1/mock-interviews/my/competencies"), candidate)).path("data");
        assertEquals(85, scores.path("chuyenMon").asInt());
        assertEquals(80, scores.path("duAn").asInt());
        assertEquals(75, scores.path("tuDuy").asInt());
        assertEquals(70, scores.path("truyenDat").asInt());
        assertFalse(scores.has("mucKhop"), "dashboard contract exposes only its four displayed dimensions");

        JsonNode strangerScores = read(call(get("/api/v1/mock-interviews/my/competencies"), stranger)).path("data");
        assertEquals(0, strangerScores.path("chuyenMon").asInt());
        assertEquals(0, strangerScores.path("duAn").asInt());
        assertEquals(0, strangerScores.path("tuDuy").asInt());
        assertEquals(0, strangerScores.path("truyenDat").asInt());

        JsonNode noDataScores = read(call(get("/api/v1/mock-interviews/my/competencies"), noDataCandidate)).path("data");
        assertTrue(noDataScores.path("chuyenMon").isNull());
        assertTrue(noDataScores.path("duAn").isNull());
        assertTrue(noDataScores.path("tuDuy").isNull());
        assertTrue(noDataScores.path("truyenDat").isNull());
    }

    private void persistReport(User owner, int chuyenMon, int duAn, int tuDuy, int truyenDat) {
        InterviewSession session = sessionRepository.save(InterviewSession.builder()
                .candidate(owner).mode(InterviewMode.AI_LIVE).status(InterviewSessionStatus.COMPLETED)
                .completedAt(LocalDateTime.now()).build());
        reportRepository.save(InterviewReport.builder().session(session).rubricVersion("test")
                .chuyenMon(chuyenMon).duAn(duAn).tuDuy(tuDuy).truyenDat(truyenDat)
                .mucKhop(50).overallScore((chuyenMon + duAn + tuDuy + truyenDat + 50) / 5).build());
    }

    // ==================== 7–8. evaluation và report ==========

    @Test
    @DisplayName("07: báo cáo archetype do server tạo là immutable; rubric client không thể ghi đè")
    void testClientCannotReplaceServerOwnedArchetypeReport() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);

        // finish đã tự tạo báo cáo, đúng một dòng
        assertEquals(1, count("select count(*) from interview_report"),
                "finish phải tạo báo cáo tự động, không chờ ứng viên nộp");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id));

        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation", evaluationBody(goodRubric())), candidate),
                400, "Báo cáo đã được nộp");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id));
        assertEquals(1, count("select count(*) from interview_report"), "một phiên tối đa một report");
    }

    @Test
    @DisplayName("08: chưa finish thì không có report; sau finish report archetype không thể bị client ghi đè")
    void testEvaluationRequiresCompletedSessionAndPreservesArchetypeReport() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);

        // còn IN_PROGRESS: chưa chấm, chưa có báo cáo
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation", evaluationBody(goodRubric())), candidate),
                400, "Phiên chưa kết thúc");
        assertEquals(0, count("select count(*) from interview_report"));
        expect(call(get("/api/v1/mock-interviews/" + id + "/report"), candidate), 404,
                "Chưa có báo cáo cho phiên phỏng vấn này");

        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);
        assertEquals(1, count("select count(*) from interview_report"), "finish phải tự tạo báo cáo");

        // Báo cáo archetype do server sở hữu không được thay bằng rubric do client gửi.
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation",
                evaluationBody(goodRubric(), AvatarArchetypeEvaluationService.VERSION)), candidate),
                400, "Báo cáo đã được nộp");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id));

        assertEquals(1, count("select count(*) from interview_report"),
                "request client không được xóa hay nhân đôi báo cáo server-owned");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id),
                "request client không được ghi đè báo cáo đang có");

        // rubricVersion bắt buộc
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation",
                evaluationBody(goodRubric(), "  ")), candidate), 400, null);
        assertEquals(1, count("select count(*) from interview_report"));

        // Body lỗi vẫn không được phép thay báo cáo server-owned.
        Map<String, Object> tooLong = new LinkedHashMap<>();
        tooLong.put("rubric", goodRubric());
        tooLong.put("rubricVersion", "2026-10-v1");
        tooLong.put("strengths", "s".repeat(4001));
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation",
                objectMapper.writeValueAsString(tooLong)), candidate), 400, null);
        assertEquals(1, count("select count(*) from interview_report"),
                "report vẫn chỉ có một dòng");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id));
    }

    // ==================== 9. trần 40 lượt ==========

    @Test
    @DisplayName("09: lượt thứ 41 bị 400 'Phiên đã đạt số lượt tối đa', interview_answers vẫn 40 dòng")
    void testTurnCapAtForty() throws Exception {
        long id = startAvatar();
        for (int i = 0; i < 40; i++) {
            MvcResult res = turn(id, "Câu " + i, "Trả lời " + i, true, null);
            assertEquals(200, res.getResponse().getStatus(),
                    "lượt " + i + " phải chốt được, actual=" + text(res));
        }
        assertEquals(40, currentQuestionIndex(id));
        assertEquals(40, answerCount(id));

        expect(turn(id, "Câu 40", "Trả lời 40", true, null), 400, "Phiên đã đạt số lượt tối đa, hãy kết thúc");
        // kể cả nháp cũng không ghi nổi: trần chặn mọi write, không chỉ confirm
        expect(turn(id, "Câu 40", "Trả lời 40", false, null), 400, "Phiên đã đạt số lượt tối đa, hãy kết thúc");
        assertEquals(40, answerCount(id));
        assertEquals(40, currentQuestionIndex(id));

        // giữa chừng vẫn finish được, không buộc phải trả lời hết
        JsonNode finished = read(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate))
                .path("data");
        assertEquals("COMPLETED", finished.path("session").path("status").asText());
        assertEquals(40, finished.path("transcript").size());
        assertEquals(AvatarArchetypeEvaluationService.VERSION,
                finished.path("report").path("rubricVersion").asText(),
                "finish phải trả kèm báo cáo archetype của phiên avatar");
    }

    // ==================== 10. số câu chọn + nhận xét từng câu ==========

    @Test
    @DisplayName("10: khi AI provider lỗi, finish ghi trạng thái chưa chấm và không bịa điểm")
    void testPerAnswerProviderFailureDoesNotInventFeedback() throws Exception {
        MvcResult started = call(post("/api/v1/mock-interviews",
                "{\"mode\":\"AVATAR\",\"jobId\":" + job.getId() + ",\"questionCount\":3}"), candidate);
        assertEquals(200, started.getResponse().getStatus(), text(started));
        JsonNode session = read(started).path("data");
        long id = session.path("id").asLong();
        assertEquals(3, session.path("questionCount").asInt(), "avatar phải giữ số câu ứng viên chọn");

        expect(turn(id, "Câu 0", "Em làm dự án React 3 tháng và giảm 40% thời gian tải vì dùng code splitting.", true, null),
                200, null);
        expect(turn(id, "Câu 1", "Em dùng Redis cache cho API, giảm 60% truy vấn database.", true, null), 200, null);
        expect(turn(id, "Câu 2", "Em chưa có kinh nghiệm với Kubernetes.", true, null), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);

        for (int i = 0; i < 3; i++) {
            Integer score = jdbcTemplate.queryForObject(
                    "select score from interview_answers where session_id = ? and question_index = ?",
                    Integer.class, id, i);
            assertNull(score, "không có kết quả AI thì không được tự tạo điểm câu " + i);
            String feedback = jdbcTemplate.queryForObject(
                    "select feedback from interview_answers where session_id = ? and question_index = ?",
                    String.class, id, i);
            assertNull(feedback, "không có kết quả AI thì không được tự tạo nhận xét câu " + i);
        }
        assertEquals(AvatarArchetypeEvaluationService.VERSION, jdbcTemplate.queryForObject(
                "select rubric_version from interview_report where session_id = ?", String.class, id));
        assertEquals("UNSCORED", jdbcTemplate.queryForObject(
                "select status from interview_report where session_id = ?", String.class, id));
    }

    // ==================== 11. không đụng luồng có chủ ==========

    @Test
    @DisplayName("11: cả luồng avatar không sửa một dòng applications hay interview_slots nào")
    void testAvatarFlowLeavesApplicationsAndSlotsUntouched() throws Exception {
        Application application = applicationRepository.save(Application.builder()
                .candidate(candidate).job(job).status(ApplicationStatus.PENDING).build());
        InterviewSlot slot = slotRepository.save(InterviewSlot.builder()
                .employer(employer).bookedBy(candidate)
                .startTime(LocalDateTime.now().plusDays(2))
                .endTime(LocalDateTime.now().plusDays(2).plusHours(1))
                .cancelled(false).build());
        // snapshot nguyên dòng, kể cả updated_at: "không đổi bản ghi" phải đo từng cột
        Map<String, Object> appRow = row("applications", application.getId());
        Map<String, Object> slotRow = row("interview_slots", slot.getId());

        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);
        expect(turn(id, "Câu 1", "Bản nháp 1", false, null), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation", evaluationBody(goodRubric())), candidate),
                400, "Báo cáo đã được nộp");
        expect(call(get("/api/v1/mock-interviews/" + id + "/report"), candidate), 200, null);

        // điểm avatar là decision-support: không tự đẩy ApplicationStatus, không đụng slot đã hẹn
        assertEquals(appRow, row("applications", application.getId()),
                "applications phải y nguyên sau toàn bộ luồng avatar");
        assertEquals(slotRow, row("interview_slots", slot.getId()),
                "interview_slots phải y nguyên sau toàn bộ luồng avatar");
        // overallScore của session để trung: điểm thật nằm ở interview_report, không phải con số 0 giả
        assertNull(sessionRepository.findById(id).orElseThrow().getOverallScore());
        assertNull(reportRepository.findBySession(sessionRepository.findById(id).orElseThrow())
                .orElseThrow().getOverallScore());
    }

    // ==================== 12. xóa phiên có report ==========

    @Test
    @DisplayName("12: DELETE phiên avatar xóa cả report lẫn transcript, không để FK chặn (interview_report là bảng mới)")
    void testDeleteSessionRemovesReportAndAnswers() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0", "Trả lời 0", true, null), 200, null);
        expect(turn(id, "Câu 1", "Bản nháp 1", false, null), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate), 200, null);
        expect(call(post("/api/v1/mock-interviews/" + id + "/evaluation", evaluationBody(goodRubric())), candidate),
                400, "Báo cáo đã được nộp");
        assertEquals(1, count("select count(*) from interview_report"));

        expect(call(delete("/api/v1/mock-interviews/" + id), candidate), 200, "Đã xóa phiên luyện tập");

        assertTrue(sessionRepository.findById(id).isEmpty());
        assertEquals(0, answerCount(id));
        assertEquals(0, count("select count(*) from interview_report"),
                "còn dòng report là FK chặn xóa, endpoint trả 500");
        expect(call(get("/api/v1/mock-interviews/" + id), candidate), 404, "Không tìm thấy phiên phỏng vấn");
    }

    // ==================== 13–14. báo cáo tự động ==========

    @Test
    @DisplayName("13: finish AVATAR tạo báo cáo archetype từ transcript và trả kèm trong result")
    void testFinishAutoCreatesAvatarReport() throws Exception {
        long id = startAvatar();
        expect(turn(id, "Câu 0",
                "Em đã triển khai dự án thanh toán cho khách hàng, phân tích nguyên nhân lỗi và "
                        + "đưa ra giải pháp tối ưu; kết quả giảm 40% thời gian xử lý.",
                true, null), 200, null);
        // bản nháp chưa chốt không được tính vào báo cáo
        expect(turn(id, "Câu 1", "Bản nháp chưa chốt", false, null), 200, null);

        JsonNode finished = read(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate))
                .path("data");
        JsonNode report = finished.path("report");
        assertFalse(report.isMissingNode() || report.isNull(), "finish phải trả kèm report");
        assertEquals(AvatarArchetypeEvaluationService.VERSION, report.path("rubricVersion").asText());
        assertEquals(id, report.path("sessionId").asLong());
        assertEquals("SERVER_ARCHETYPE_RUBRIC", report.path("source").asText());
        assertEquals("UNSCORED", report.path("status").asText());
        assertTrue(report.path("evaluations").isArray());
        assertEquals(1, report.path("evaluations").size(), "bản nháp chưa chốt không được đánh giá");
        assertTrue(report.path("overallScore").isNull(), "không có AI score thì tổng điểm phải null");
        assertEquals(1, count("select count(*) from interview_report"));

        // GET report và GET result cùng trả báo cáo đó
        JsonNode fetched = read(call(get("/api/v1/mock-interviews/" + id + "/report"), candidate)).path("data");
        assertEquals(report.path("id").asLong(), fetched.path("id").asLong());
        assertEquals(report.path("overallScore"), fetched.path("overallScore"));
        JsonNode result = read(call(get("/api/v1/mock-interviews/" + id), candidate)).path("data");
        assertEquals(report.path("id").asLong(), result.path("report").path("id").asLong());

        // finish lần hai không tạo báo cáo mới, cũng không đổi báo cáo đang có
        JsonNode again = read(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate)).path("data");
        assertEquals(report.path("id").asLong(), again.path("report").path("id").asLong());
        assertEquals(1, count("select count(*) from interview_report"));
    }

    @Test
    @DisplayName("14: finish MOCK/KNOWLEDGE không tạo interview_report — báo cáo tự động chỉ dành cho AVATAR")
    void testFinishNonAvatarDoesNotCreateReport() throws Exception {
        long id = startSession("{\"mode\":\"MOCK\",\"jobId\":" + job.getId() + ",\"questionCount\":3}");
        expect(turn(id, null, "Trả lời câu trắc nghiệm", null, null), 200, null);

        JsonNode finished = read(call(post("/api/v1/mock-interviews/" + id + "/finish", null), candidate))
                .path("data");
        assertTrue(finished.path("report").isMissingNode() || finished.path("report").isNull(),
                "phiên không phải AVATAR không có rubric 5 chiều");
        assertEquals(0, count("select count(*) from interview_report"));
    }

    // ==================== helpers ==========

    private String startAvatarBody(long jobId) {
        return "{\"mode\":\"AVATAR\",\"jobId\":" + jobId + "}";
    }

    private long startAvatar() throws Exception {
        return startSession(startAvatarBody(job.getId()));
    }

    private long startSession(String body) throws Exception {
        MvcResult result = call(post("/api/v1/mock-interviews", body), candidate);
        assertEquals(200, result.getResponse().getStatus(), text(result));
        return read(result).path("data").path("id").asLong();
    }

    /** Một lượt của phiên AVATAR; questionIndex == null nghĩa là FE không chỉ định lượt tường minh. */
    private MvcResult turn(long sessionId, String questionText, String answerText,
                           Boolean confirm, Integer questionIndex) throws Exception {
        return turn(sessionId, questionText, answerText, confirm, questionIndex, candidate);
    }

    private MvcResult turn(long sessionId, String questionText, String answerText, Boolean confirm,
                           Integer questionIndex, User actor) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        if (questionText != null) {
            body.put("questionText", questionText);
        }
        body.put("answerText", answerText);
        if (confirm != null) {
            body.put("confirm", confirm);
        }
        if (questionIndex != null) {
            body.put("questionIndex", questionIndex);
        }
        body.put("durationSec", 42);
        return call(post("/api/v1/mock-interviews/" + sessionId + "/answer",
                objectMapper.writeValueAsString(body)), actor);
    }

    private Map<String, Object> goodRubric() {
        Map<String, Object> rubric = new LinkedHashMap<>();
        rubric.put("chuyenMon", 80);
        rubric.put("duAn", 70);
        rubric.put("tuDuy", 75);
        rubric.put("truyenDat", 60);
        rubric.put("mucKhop", 85);
        return rubric;
    }

    private String evaluationBody(Map<String, Object> rubric) throws Exception {
        return evaluationBody(rubric, "2026-10-v1");
    }

    private String evaluationBody(Map<String, Object> rubric, String rubricVersion) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("rubric", rubric);
        body.put("rubricVersion", rubricVersion);
        return objectMapper.writeValueAsString(body);
    }

    private MvcResult call(MockHttpServletRequestBuilder builder) throws Exception {
        return call(builder, candidate);
    }

    private MvcResult call(MockHttpServletRequestBuilder builder, User actor) throws Exception {
        return mockMvc.perform(as(actor, builder)).andReturn();
    }

    private MockHttpServletRequestBuilder post(String path, String body) {
        MockHttpServletRequestBuilder builder = MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            builder.content(body);
        }
        return builder;
    }

    private MockHttpServletRequestBuilder get(String path) {
        return MockMvcRequestBuilders.get(path);
    }

    private MockHttpServletRequestBuilder as(User actor, MockHttpServletRequestBuilder call) {
        return call.with(user(actor.getEmail()).roles(actor.getRole().name().replace("ROLE_", ""))).with(csrf());
    }

    private void expect(MvcResult result, int status, String messagePart) {
        assertEquals(status, result.getResponse().getStatus(), "response body=" + text(result));
        if (messagePart != null) {
            String message = read(result).path("message").asText();
            assertTrue(message.contains(messagePart),
                    "mong message chứa '" + messagePart + "', actual='" + message + "'");
        }
    }

    private JsonNode read(MvcResult result) {
        try {
            return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("Không đọc được JSON response: " + text(result), e);
        }
    }

    private String text(MvcResult result) {
        try {
            return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "<không đọc được body>";
        }
    }

    /** Nguyên một dòng để so "không đổi bản ghi" ở cấp cột, không chỉ cấp trạng thái. */
    private Map<String, Object> row(String table, long id) {
        return jdbcTemplate.queryForMap("select * from " + table + " where id = ?", id);
    }

    private int answerCount(long sessionId) {
        return count("select count(*) from interview_answers where session_id = " + sessionId);
    }

    private int currentQuestionIndex(long sessionId) {
        return jdbcTemplate.queryForObject(
                "select current_question_index from interview_sessions where id = ?", Integer.class, sessionId);
    }

    private int count(String sql) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class);
        return value == null ? 0 : value;
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private User save(String email, String fullName, Role role) {
        return userRepository.save(User.builder().email(email).password(passwordEncoder.encode(PASSWORD))
                .fullName(fullName).role(role).enabled(true).locked(false).build());
    }
}
