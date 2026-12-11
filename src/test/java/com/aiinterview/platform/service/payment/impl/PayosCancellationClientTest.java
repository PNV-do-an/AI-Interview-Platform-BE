package com.aiinterview.platform.service.payment.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.entity.PayosTransaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PayosCancellationClientTest {
    private PayosCancellationClient client;
    private MockRestServiceServer server;
    private final PayosTransaction payment = PayosTransaction.builder().orderCode(123L).amount(100000L).build();

    @BeforeEach
    void setup() {
        client = new PayosCancellationClient(new RestTemplateBuilder(), new ObjectMapper());
        ReflectionTestUtils.setField(client, "clientId", "client");
        ReflectionTestUtils.setField(client, "apiKey", "key");
        ReflectionTestUtils.setField(client, "checksumKey", "secret");
        ReflectionTestUtils.setField(client, "baseUrl", "https://payos.test");
        server = MockRestServiceServer.bindTo(
                (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate")).build();
    }

    private void expectCancel(boolean error) {
        var response = server.expect(requestTo("https://payos.test/v2/payment-requests/123/cancel"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("x-api-key", "key"));
        response.andRespond(error ? withServerError() : withSuccess("{}", MediaType.APPLICATION_JSON));
    }

    private void expectStatus(String status, long amountPaid, boolean validSignature) throws Exception {
        String canonical = "amount=100000&amountPaid=" + amountPaid + "&orderCode=123&status=" + status;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = validSignature
                ? HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))) : "invalid";
        String body = "{\"code\":\"00\",\"data\":{\"amount\":100000,\"amountPaid\":" + amountPaid
                + ",\"orderCode\":123,\"status\":\"" + status + "\"},\"signature\":\"" + signature + "\"}";
        server.expect(requestTo("https://payos.test/v2/payment-requests/123"))
                .andExpect(method(HttpMethod.GET)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    void confirmedCancellation_returnsCancelled() throws Exception {
        expectCancel(false);
        expectStatus("CANCELLED", 0, true);
        assertThat(client.cancel(payment)).isEqualTo(PayosCancellationClient.Outcome.CANCELLED);
        server.verify();
    }

    @Test
    void cancelErrorButAlreadyPaid_returnsPaid() throws Exception {
        expectCancel(true);
        expectStatus("PAID", 100000, true);
        assertThat(client.cancel(payment)).isEqualTo(PayosCancellationClient.Outcome.PAID);
        server.verify();
    }

    @Test
    void pendingAfterCancelError_refusesCancellation() throws Exception {
        expectCancel(true);
        expectStatus("PENDING", 0, true);
        assertThatThrownBy(() -> client.cancel(payment)).isInstanceOf(BadRequestException.class);
        server.verify();
    }

    @Test
    void invalidSignature_refusesCancellation() throws Exception {
        expectCancel(false);
        expectStatus("CANCELLED", 0, false);
        assertThatThrownBy(() -> client.cancel(payment)).isInstanceOf(BadRequestException.class);
        server.verify();
    }

    @Test
    void cancelledButPartiallyPaid_refusesCancellation() throws Exception {
        expectCancel(false);
        expectStatus("CANCELLED", 50000, true);
        assertThatThrownBy(() -> client.cancel(payment)).isInstanceOf(BadRequestException.class);
        server.verify();
    }
}
