# Batch 4 - khung credit AI (MOC 2a/2b): template, pricing, ledger, feature config,
# maintenance job va cac handler da tach prompt ra khoi OpenAiClient.
$root = 'src/test/java/com/aiinterview/platform/service/ai/credit'

$sources = @(
  "$root/AiExecutionTemplateTest.java",
  "$root/AiPricingServiceTest.java",
  "$root/AiFeatureConfigServiceTest.java",
  "$root/CreditLedgerServiceTest.java",
  "$root/AiCreditMaintenanceJobTest.java",
  "$root/handler/ScanCvHandlersTest.java",
  "$root/handler/ExtractJdSkillsHandlerTest.java"
)

$tests = @(
  'com.aiinterview.platform.service.ai.credit.AiExecutionTemplateTest',
  'com.aiinterview.platform.service.ai.credit.AiPricingServiceTest',
  'com.aiinterview.platform.service.ai.credit.AiFeatureConfigServiceTest',
  'com.aiinterview.platform.service.ai.credit.CreditLedgerServiceTest',
  'com.aiinterview.platform.service.ai.credit.AiCreditMaintenanceJobTest',
  'com.aiinterview.platform.service.ai.credit.handler.ScanCvHandlersTest',
  'com.aiinterview.platform.service.ai.credit.handler.ExtractJdSkillsHandlerTest'
)

& "$PSScriptRoot\compile-and-run.ps1" -SourceList ($sources -join ',') -TestList ($tests -join ',')
exit $LASTEXITCODE
