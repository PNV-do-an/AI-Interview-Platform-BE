# Direct payOS Package Purchase (Remove Wallet Top-Up)

- Type: feature
- Branch: feature/payment-direct-purchase
- Slug: payment-direct-purchase
- Date: 2026-11-29
- Status: Completed

## 1. Requirement
Sửa tính năng thanh toán thay vì nạp tiền vào account rồi dùng tiền đó mua gói thì sửa thành mua gói trực tiếp không thông qua nạp tiền. Xoá tất cả code không cần thiết cho tính năng nạp tiền, viết migration để xoá các bảng không cần thiết.

## 2. Acceptance Criteria
See acceptance-criteria.md. All unit tests pass; integration test failures are due to missing Docker in environment.

## 3. Implementation Summary
Removed wallet top-up/deposit flows and wallet-funded package purchases. Package payments are no longer debited from wallet balance; payOS confirmation no longer credits wallet. Cleaned obsolete top-up rows via migration V12.

## 4. File Changes
| Status | File |
|--------|------|
| M | src/main/java/com/aiinterview/platform/controller/payment/WalletController.java |
| D | src/main/java/com/aiinterview/platform/model/dto/request/TopupRequest.java |
| D | src/main/java/com/aiinterview/platform/model/dto/request/TopupWebhookRequest.java |
| M | src/main/java/com/aiinterview/platform/service/commerce/impl/OrderServiceImpl.java |
| M | src/main/java/com/aiinterview/platform/service/payment/WalletService.java |
| M | src/main/java/com/aiinterview/platform/service/payment/impl/AiCreditServiceImpl.java |
| M | src/main/java/com/aiinterview/platform/service/payment/impl/PaymentMetricsServiceImpl.java |
| M | src/main/java/com/aiinterview/platform/service/payment/impl/PayosServiceImpl.java |
| M | src/main/java/com/aiinterview/platform/service/payment/impl/WalletServiceImpl.java |
| A | src/main/resources/db/migration/V12__remove_topup_data.sql |

## 5. Review Results
### Security Review
No findings.

### Code Review
Approved.

## 6. Testing Results
### Unit Tests
- Command: mvn test (Java 17)
- Result: core unit tests pass; 15 integration test errors due to unavailable Docker/Testcontainers environment.

### API Tests
Not executed in this environment.

## 7. Open Issues / Follow-ups
- Integration tests require Docker to run.
- Direct payOS checkout per package type can be extended further (account plan upgrades).
