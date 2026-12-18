package com.aiinterview.platform.service.auth.impl;

import com.aiinterview.platform.common.exception.InvalidAccountException;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.enums.OauthProvider;
import com.aiinterview.platform.model.repository.UserOauthLinkRepository;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.service.auth.GoogleAuthInterface;
import com.aiinterview.platform.service.auth.OauthIdentity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class GoogleAuthInterfaceImpl implements GoogleAuthInterface {

    private static final String TOKENINFO_URL = "https://oauth2.googleapis.com/tokeninfo?id_token=";

    private final UserRepository userRepository;
    private final UserOauthLinkRepository userOauthLinkRepository;
    private final PasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper = new ObjectMapper();
    /** Bean từ HttpClientConfig — điểm tiêm để test các nhánh sau lời gọi HTTP. */
    private final HttpClient httpClient;

    @Value("${GOOGLE_CLIENT_ID:}")
    private String clientId;

    @Override
    public String getClientId() {
        return clientId == null ? "" : clientId;
    }

    @Override
    public User loginWithGoogle(String idToken, HttpServletRequest request) {
        OauthIdentity identity = verifyGoogleIdentity(idToken);
        return OauthLoginSupport.resolveOrCreate(
                identity, userRepository, userOauthLinkRepository, passwordEncoder);
    }

    @Override
    public OauthIdentity verifyGoogleIdentity(String idToken) {
        if (clientId == null || clientId.isBlank()) {
            throw new InvalidAccountException("Đăng nhập Google chưa được cấu hình trên hệ thống");
        }
        if (idToken == null || idToken.isBlank()) {
            throw new InvalidAccountException("Thiếu token Google");
        }

        JsonNode claims = verifyTokenWithGoogle(idToken);

        String aud = claims.path("aud").asText("");
        if (!clientId.equals(aud)) {
            throw new InvalidAccountException("Token Google không thuộc ứng dụng này");
        }
        String iss = claims.path("iss").asText("");
        if (!iss.equals("https://accounts.google.com") && !iss.equals("accounts.google.com")) {
            throw new InvalidAccountException("Nguồn phát hành token không hợp lệ");
        }
        long exp = claims.path("exp").asLong(0);
        if (exp <= Instant.now().getEpochSecond()) {
            throw new InvalidAccountException("Token Google đã hết hạn");
        }

        String email = claims.path("email").asText("");
        if (email.isBlank() || !claims.path("email_verified").asBoolean(false)) {
            throw new InvalidAccountException("Email Google chưa được xác minh");
        }

        return new OauthIdentity(
                OauthProvider.GOOGLE,
                claims.path("sub").asText(""),
                email,
                "",
                claims.path("name").asText(""));
    }

    private JsonNode verifyTokenWithGoogle(String idToken) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(TOKENINFO_URL + idToken))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                throw new InvalidAccountException("Google token không hợp lệ");
            }
            return objectMapper.readTree(res.body());
        } catch (InvalidAccountException e) {
            throw e;
        } catch (Exception e) {
            throw new InvalidAccountException("Không thể xác minh token Google: " + e.getMessage());
        }
    }
}
