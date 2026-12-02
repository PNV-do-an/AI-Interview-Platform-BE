# Batch 3 - các test từng nằm ngoài harness (49 test / 9 class), chạy được offline.
# Khong gom TwoFactorIntegrationTest vi no can Docker + MySQL (@SpringBootTest + Testcontainers).
# Thưc hiện test các chức năng phụ liên quan đến các chức năng chính. 
$root = 'src/test/java/com/aiinterview/platform'

$sources = @(
  "$root/service/job/impl/PositionRecommendationServiceImplTest.java",
  "$root/common/util/SkillMatcherTest.java",
  "$root/common/util/LevelRankTest.java",
  "$root/common/util/SkillKeysTest.java",
  "$root/common/util/QuestionContentKeyTest.java",
  "$root/common/util/JobTextSanitizerTest.java",
  "$root/service/interview/impl/QuestionBankServiceImplTest.java",
  "$root/service/interview/impl/QuestionSetRotationServiceImplTest.java",
  "$root/service/interview/impl/AIQuestionServiceImplTest.java",
  "$root/service/interview/impl/QuestionSetServiceImplTest.java",
  "$root/service/interview/impl/StudyProgramServiceImplTest.java",
    "$root/service/interview/impl/StudySetCatalogServiceImplTest.java",
  "$root/service/interview/impl/SkillSelectionFlowTest.java",
  "$root/service/interview/impl/AnswerGradingFlowTest.java",
  "$root/service/interview/impl/ProgramSummaryServiceTest.java",
  "$root/service/interview/impl/InterviewReminderServiceImplTest.java",
  "$root/service/interview/InterviewQuestionPlannerTest.java",
  "$root/service/interview/impl/InterviewSeedServiceImplTest.java",
  "$root/service/interview/impl/MockInterviewServiceImplTest.java",
  "$root/service/document/impl/CvServiceImplTest.java",
  "$root/service/ai/AvatarReportEvaluatorTest.java",
  "$root/service/admin/impl/AdminPositionServiceImplTest.java",
  "$root/service/admin/impl/QuestionSetAdminServiceTest.java",
  "$root/service/infra/impl/EmailServiceImplGmailTest.java",
  "$root/model/dto/request/RegisterRequestValidationTest.java",
  "$root/service/job/impl/JdSkillSetServiceImplTest.java",
  "$root/service/job/impl/JdMatchServiceImplTest.java",
  "$root/service/job/impl/PositionOptionServiceImplTest.java",
  "$root/service/admin/impl/AdminJdServiceImplTest.java"
)

$tests = @(
  'com.aiinterview.platform.service.job.impl.PositionRecommendationServiceImplTest',
  'com.aiinterview.platform.common.util.SkillMatcherTest',
  'com.aiinterview.platform.common.util.LevelRankTest',
  'com.aiinterview.platform.common.util.SkillKeysTest',
  'com.aiinterview.platform.common.util.QuestionContentKeyTest',
  'com.aiinterview.platform.common.util.JobTextSanitizerTest',
  'com.aiinterview.platform.service.interview.impl.QuestionBankServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.QuestionSetRotationServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.AIQuestionServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.QuestionSetServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.StudyProgramServiceImplTest',
    'com.aiinterview.platform.service.interview.impl.StudySetCatalogServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.SkillSelectionFlowTest',
  'com.aiinterview.platform.service.interview.impl.AnswerGradingFlowTest',
  'com.aiinterview.platform.service.interview.impl.ProgramSummaryServiceTest',
  'com.aiinterview.platform.service.interview.impl.InterviewReminderServiceImplTest',
  'com.aiinterview.platform.service.interview.InterviewQuestionPlannerTest',
  'com.aiinterview.platform.service.interview.impl.InterviewSeedServiceImplTest',
  'com.aiinterview.platform.service.interview.impl.MockInterviewServiceImplTest',
  'com.aiinterview.platform.service.document.impl.CvServiceImplTest',
  'com.aiinterview.platform.service.ai.AvatarReportEvaluatorTest',
  'com.aiinterview.platform.service.admin.impl.AdminPositionServiceImplTest',
  'com.aiinterview.platform.service.admin.impl.QuestionSetAdminServiceTest',
  'com.aiinterview.platform.service.infra.impl.EmailServiceImplGmailTest',
  'com.aiinterview.platform.model.dto.request.RegisterRequestValidationTest',
  'com.aiinterview.platform.service.job.impl.JdSkillSetServiceImplTest',
  'com.aiinterview.platform.service.job.impl.JdMatchServiceImplTest',
  'com.aiinterview.platform.service.job.impl.PositionOptionServiceImplTest',
  'com.aiinterview.platform.service.admin.impl.AdminJdServiceImplTest'
)

& "$PSScriptRoot\compile-and-run.ps1" -SourceList ($sources -join ',') -TestList ($tests -join ',')
exit $LASTEXITCODE
