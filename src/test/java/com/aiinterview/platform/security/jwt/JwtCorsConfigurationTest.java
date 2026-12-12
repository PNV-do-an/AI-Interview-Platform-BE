package com.aiinterview.platform.security.jwt;

import com.aiinterview.platform.common.RequestIdFilter;
import com.aiinterview.platform.service.auth.UserService;
import com.aiinterview.platform.service.auth.UserSessionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.CorsConfiguration;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class JwtCorsConfigurationTest {
    private JwtSecurityConfig config(String origins) {
        JwtSecurityConfig config = new JwtSecurityConfig(mock(UserService.class),
                mock(UserSessionService.class), new ObjectMapper(), mock(RequestIdFilter.class));
        ReflectionTestUtils.setField(config, "allowedOrigins", origins);
        return config;
    }

    private MockHttpServletRequest request(String origin, boolean preflight) {
        MockHttpServletRequest request = new MockHttpServletRequest(preflight ? "OPTIONS" : "GET", "/api/v1/orders/admin/all");
        request.addHeader("Origin", origin);
        if (preflight) {
            request.addHeader("Access-Control-Request-Method", "GET");
            request.addHeader("Access-Control-Request-Headers", "Authorization");
        }
        return request;
    }

    @Test
    void allowedOriginPreflight_supportsBearerWithoutCredentials() throws Exception {
        var config = config(" https://app.example.com, http://localhost:3000,https://app.example.com ");
        var request = request("https://app.example.com", true);
        CorsConfiguration cors = config.corsConfigurationSource().getCorsConfiguration(request);
        var response = new MockHttpServletResponse();
        assertThat(new DefaultCorsProcessor().processRequest(cors, request, response)).isTrue();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("https://app.example.com");
        assertThat(response.getHeader("Access-Control-Allow-Headers")).containsIgnoringCase("Authorization");
        assertThat(response.getHeader("Access-Control-Allow-Credentials")).isNull();
        assertThat(cors.getAllowedOrigins()).hasSize(2);
    }

    @Test
    void foreignOriginRejected_forActualAndPreflightRequests() throws Exception {
        var config = config("https://app.example.com");
        for (boolean preflight : new boolean[]{false, true}) {
            var request = request("https://app.example.com.evil.test", preflight);
            var cors = config.corsConfigurationSource().getCorsConfiguration(request);
            var response = new MockHttpServletResponse();
            assertThat(new DefaultCorsProcessor().processRequest(cors, request, response)).isFalse();
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.getHeader("Access-Control-Allow-Origin")).isNull();
        }
    }

    @Test
    void credentialsCanBeExplicitlyEnabledWithExactOrigins() {
        var config = config("https://app.example.com");
        ReflectionTestUtils.setField(config, "allowCredentials", true);
        var cors = config.corsConfigurationSource().getCorsConfiguration(request("https://app.example.com", false));
        assertThat(cors.getAllowCredentials()).isTrue();
        assertThat(cors.checkOrigin("https://untrusted.example.com")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " , ", "*", "https://*.example.com", "https://app.example.com/path",
            "https://app.example.com/", "https://app.example.com?x=1", "file:///tmp", "https://user@app.example.com"})
    void invalidOriginConfigurationFails(String origins) {
        assertThatThrownBy(() -> config(origins).corsConfigurationSource())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
