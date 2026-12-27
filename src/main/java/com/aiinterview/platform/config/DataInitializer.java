package com.aiinterview.platform.config;

import com.aiinterview.platform.model.entity.ServicePackage;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.Role;
import com.aiinterview.platform.model.repository.ServicePackageRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Seed một tài khoản Admin mặc định khi DB chưa có user nào,
 * và các gói dịch vụ mẫu khi chưa có gói nào.
 * Chỉ chạy một lần lúc startup; nếu đã có dữ liệu thì bỏ qua.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ServicePackageRepository servicePackageRepository;

    private static final String DEFAULT_ADMIN_EMAIL    = "admin@aiinterview.com";
    private static final String DEFAULT_ADMIN_NAME     = "Super Admin";

    @Value("${app.admin.default-password:Admin@12345}")
    private String defaultAdminPassword;

    /** Chỉ bật ở stack local/docker (xem docker-compose.yml); production để false. */
    @Value("${app.seed.test-accounts:false}")
    private boolean seedTestAccounts;

    @Value("${app.seed.test-password:Test@12345}")
    private String testPassword;

    @Override
    public void run(ApplicationArguments args) {
        seedAdmin();
        seedLocalAccounts();
        seedServicePackages();
    }

    private void seedAdmin() {
        if (userRepository.existsByEmail(DEFAULT_ADMIN_EMAIL)) {
            log.info("Admin account already exists — skipping seed.");
            return;
        }

        User admin = User.builder()
                .email(DEFAULT_ADMIN_EMAIL)
                .password(passwordEncoder.encode(defaultAdminPassword))
                .fullName(DEFAULT_ADMIN_NAME)
                .role(Role.ROLE_ADMIN)
                .enabled(true)
                .locked(false)
                .build();

        userRepository.save(admin);
        log.info("=== Default admin created: {} ===", DEFAULT_ADMIN_EMAIL);
    }

    /**
     * Tài khoản test đã xác thực sẵn, để chạy Postman mà không cần Gmail API.
     *
     * <p>Luồng register thật tạo user ở trạng thái {@code enabled=false} rồi gửi mail xác thực;
     * thiếu {@code GMAIL_*} thì {@code EmailServiceImpl} ném {@code MailDeliveryException} và cả
     * transaction rollback (client nhận 502), nên chưa cấu hình mail thì không có đường nào tạo
     * được tài khoản {@code ROLE_USER} qua HTTP. Seed ở đây lấp đúng khoảng đó và mặc định tắt.</p>
     */
    private void seedLocalAccounts() {
        if (!seedTestAccounts) {
            return;
        }
        seedAccount("candidate@aiinterview.com", "Ứng viên Test", Role.ROLE_USER);
        seedAccount("staff@aiinterview.com", "Staff Test", Role.ROLE_STAFF);
        seedAccount("interviewer@aiinterview.com", "Interviewer Test", Role.ROLE_INTERVIEWER);
    }

    private void seedAccount(String email, String fullName, Role role) {
        if (userRepository.existsByEmail(email)) {
            return;
        }
        userRepository.save(User.builder()
                .email(email)
                .password(passwordEncoder.encode(testPassword))
                .fullName(fullName)
                .role(role)
                // enabled=true sẵn: bỏ qua bước verify email nên đăng nhập được ngay.
                .enabled(true)
                .locked(false)
                .build());
        log.info("=== Seeded test account: {} ({}) ===", email, role);
    }

    private void seedServicePackages() {
        if (!servicePackageRepository.findAll().isEmpty()) {
            return;
        }

        List<ServicePackage> packages = List.of(
                ServicePackage.builder()
                        .name("Gói 1 – Free")
                        .description("Thu hút người dùng · Dành cho người mới trải nghiệm")
                        .price(0L)
                        .durationDays(30)
                        .features(List.of(
                                "1 lượt phỏng vấn AI miễn phí",
                                "5 phút phỏng vấn AI Live",
                                "Chỉ sử dụng câu hỏi dễ",
                                "Báo cáo kết quả cơ bản",
                                "Xem danh sách mentor",
                                "Không bao gồm đặt lịch mentor miễn phí"))
                        .active(true)
                        .build(),
                ServicePackage.builder()
                        .name("Gói 2 – Pro")
                        .description("Gói chủ lực · Gói trả trước dành cho sinh viên")
                        .price(99_000L)
                        .durationDays(30)
                        .features(List.of(
                                "10 lượt phỏng vấn AI",
                                "15 phút phỏng vấn AI Live",
                                "Câu hỏi dễ, trung bình và khó",
                                "Báo cáo phân tích chi tiết",
                                "Lưu lịch sử phỏng vấn",
                                "Gợi ý cải thiện câu trả lời",
                                "Hạn sử dụng 30 ngày"))
                        .active(true)
                        .build(),
                ServicePackage.builder()
                        .name("Gói 3 – Premium")
                        .description("Cao cấp · Dành cho người chuẩn bị ứng tuyển")
                        .price(299_000L)
                        .durationDays(60)
                        .features(List.of(
                                "30 lượt phỏng vấn AI",
                                "30 phút phỏng vấn AI Live",
                                "Toàn bộ cấp độ câu hỏi",
                                "Báo cáo phân tích chuyên sâu",
                                "Lưu lịch sử và theo dõi tiến độ",
                                "Ưu tiên mở khóa bộ câu hỏi chuyên ngành",
                                "Ưu đãi đặt lịch mentor tối đa 5%",
                                "Hạn sử dụng 60 ngày"))
                        .active(true)
                        .build());

        servicePackageRepository.saveAll(packages);
        log.info("=== Seeded {} service packages ===", packages.size());
    }
}
