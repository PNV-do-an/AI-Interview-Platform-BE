package com.aiinterview.platform.service.payment.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.entity.PayosTransaction;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;

/** Gateway operations only; no dependency on order business services. */
@Component
public class PayosCancellationClient {
    public enum Outcome { CANCELLED, PAID }

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.payos.client-id:}")
    private String clientId;
    @Value("${app.payos.api-key:}")
    private String apiKey;
    @Value("${app.payos.checksum-key:}")
    private String checksumKey;
    @Value("${app.payos.base-url:https://api-merchant.payos.vn}")
    private String baseUrl;

    public PayosCancellationClient(RestTemplateBuilder builder, ObjectMapper objectMapper) {
        this.restTemplate = builder.setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(15)).build();
        this.objectMapper = objectMapper;
    }

    public Outcome cancel(PayosTransaction transaction) {
        if (clientId.isBlank() || apiKey.isBlank() || checksumKey.isBlank()) {
            throw new BadRequestException("payOS cancellation is not configured");
        }
        HttpHeaders headers = new HttpHeaders();
        headers.set("x-client-id", clientId);
        headers.set("x-api-key", apiKey);
        headers.setContentType(MediaType.APPLICATION_JSON);
        String url = baseUrl + "/v2/payment-requests/" + transaction.getOrderCode();
        try {
            // Even if POST fails (including an already-paid link), GET is authoritative.
            try {
                restTemplate.postForEntity(url + "/cancel", new HttpEntity<>(
                        Map.of("cancellationReason", "Customer cancelled order"), headers), String.class);
            } catch (org.springframework.web.client.RestClientException ignored) {
                // A timeout is ambiguous: verify remotely before changing local state.
            }
            String body = restTemplate.exchange(url, HttpMethod.GET,
                    new HttpEntity<Void>(headers), String.class).getBody();
            JsonNode root = objectMapper.readTree(body);
            JsonNode data = root.path("data");
            if (!"00".equals(root.path("code").asText()) || !data.isObject()
                    || !PayosResponseSignature.isValid(root, checksumKey, objectMapper)
                    || data.path("orderCode").asLong(-1) != transaction.getOrderCode()
                    || data.path("amount").asLong(-1) != transaction.getAmount()) {
                throw new IllegalStateException("Unverified payOS response");
            }
            String status = data.path("status").asText();
            long paid = data.path("amountPaid").asLong(-1);
            if ("PAID".equals(status) && paid >= transaction.getAmount()) return Outcome.PAID;
            if (("CANCELLED".equals(status) || "EXPIRED".equals(status)) && paid == 0) {
                return Outcome.CANCELLED;
            }
            throw new IllegalStateException("Payment is pending, processing or partially paid");
        } catch (Exception e) {
            throw new BadRequestException("Chua xac minh duoc huy thanh toan; vui long thu lai sau");
        }
    }
}
