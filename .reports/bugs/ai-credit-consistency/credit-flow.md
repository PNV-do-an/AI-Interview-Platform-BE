# AI Credit Flow

## 1. Đơn vị sử dụng

- Đơn vị nghiệp vụ: `credit`.
- Đơn vị lưu trữ/tính toán: `micro-credit`.
- Quy đổi cố định: `1 credit = 1,000,000 micro-credit`.
- Các phép cộng/trừ phải thực hiện bằng số nguyên `micro-credit`, không dùng số thực.

## 2. Các nơi lưu dữ liệu

| Thành phần | Vai trò |
|---|---|
| `ai_credit_balance.balance_micro` | Số dư khả dụng hiện tại của user |
| `ai_credit_tx.amount_micro` | Lịch sử từng biến động credit |
| `ai_credit_period` | Grant, usage và phần credit đang được giữ theo tháng |
| `ai_credit_ledger` | Ledger cũ, chỉ dùng để migration/audit dữ liệu legacy |

Invariant chính:

```text
ai_credit_balance.balance_micro
= tổng amount_micro của các transaction mới
```

## 3. Luồng cộng credit

### 3.1. Mua package

```text
User mua package
  → kiểm tra package và Idempotency-Key
  → khóa wallet user
  → trừ tiền VND trong wallet
  → khóa ai_credit_balance
  → cộng credits × 1,000,000 vào balance_micro
  → ghi ai_credit_tx: PURCHASE, amount_micro dương
```

Ví dụ package có `20 credit`:

```text
amount_micro = 20 × 1,000,000 = 20,000,000
balance_micro mới = balance_micro cũ + 20,000,000
```

Request lặp lại cùng user/package/key không được cộng lần hai.

### 3.2. Grant tháng

```text
Đảm bảo period hiện tại tồn tại
  → expire grant còn dư của period trước
  → tạo AiCreditPeriod mới
  → cộng monthlyGrantMicro vào balance_micro
  → ghi ai_credit_tx: GRANT, amount_micro dương
```

Purchased credit không bị expire theo grant tháng.

### 3.3. Migration legacy

```text
Đọc từng dòng ai_credit_ledger
  → amount cũ × 1,000,000
  → ghi ai_credit_tx: LEGACY_MIGRATION
  → cộng vào ai_credit_balance
  → ghi marker cutover
```

Migration có request key theo `legacy:<rowId>` nên chạy lại không tạo transaction trùng.

## 4. Luồng trừ credit khi gọi AI

### 4.1. Reserve

```text
Resolve price
  → ước tính chi phí tối đa
  → kiểm tra monthly cap
  → khóa ai_credit_balance
  → phân bổ grant trước, purchased credit sau
  → trừ reserveMicro khỏi balance_micro
  → ghi ai_credit_tx: RESERVE, amount_micro âm
```

Reservation đồng thời lưu:

- `period` của request;
- `grant_reserved_micro`;
- `paid_reserved_micro`;
- thời hạn hết hạn reservation.

### 4.2. Thành công và settle

```text
Provider trả usage thật
  → tính billedMicro từ usage thật
  → khóa reservation
  → khóa balance
  → tính phần thực thu và phần hoàn
  → cập nhật grantUsed/paidUsed
  → ghi RESERVE thành SETTLED
  → ghi ai_credit_tx: USAGE
```

Nếu chi phí thật nhỏ hơn reservation:

```text
refund = reservedMicro - billedMicro
balance_micro += refund
```

Nếu chi phí thật lớn hơn reservation:

```text
extraDeducted = phần có thể trừ thêm từ balance
shortfall = phần còn thiếu nếu balance không đủ
```

Balance không được phép âm. Shortfall được ghi riêng để đối soát.

### 4.3. Provider lỗi hoặc output không hợp lệ

```text
Reservation còn RESERVED
  → khóa reservation
  → khóa balance
  → cộng lại toàn bộ reservedMicro
  → ghi REFUND
  → đổi reservation thành REFUNDED
```

### 4.4. Reservation hết hạn

```text
Maintenance job tìm RESERVED quá TTL
  → khóa lại từng reservation
  → nếu vẫn RESERVED thì hoàn tiền
  → ghi EXPIRE
  → đổi trạng thái thành EXPIRED
```

Settle, refund và expire phải có đúng một terminal transition.

## 5. Ví dụ tổng hợp

```text
Grant tháng       +10 credit = +10,000,000 µc
Mua package       +20 credit = +20,000,000 µc
Reserve AI         -3 credit =  -3,000,000 µc
Usage thực tế      -2 credit =  -2,000,000 µc
Hoàn reservation   +1 credit =  +1,000,000 µc
------------------------------------------
Balance cuối       30 credit = 30,000,000 µc
```

`ai_credit_ledger` không nhận transaction mới trong luồng này; nó chỉ là nguồn dữ liệu cũ để migrate và audit.
