package com.aiinterview.platform.service.payment.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.stream.Collectors;

/** Canonical signed response data: preserve scalar types inside nested JSON. */
final class PayosResponseSignature {
    private PayosResponseSignature() {}

    static boolean isValid(JsonNode root, String key, ObjectMapper mapper) throws Exception {
        JsonNode data = root.path("data");
        if (!data.isObject() || !root.path("signature").isTextual()) return false;
        String message = signable(data, mapper);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                root.path("signature").asText().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
    }

    static String signable(JsonNode data, ObjectMapper mapper) {
        TreeMap<String, String> fields = new TreeMap<>();
        var entries = data.fields();
        while (entries.hasNext()) {
            var entry = entries.next();
            JsonNode value = entry.getValue();
            try {
                fields.put(entry.getKey(), value.isContainerNode()
                        ? mapper.writeValueAsString(sorted(value)) : value.isNull() ? "" : value.asText());
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalArgumentException("Cannot canonicalize payOS response", e);
            }
        }
        return fields.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                .collect(Collectors.joining("&"));
    }

    private static Object sorted(JsonNode node) {
        if (node.isObject()) {
            Map<String, Object> map = new TreeMap<>();
            node.fields().forEachRemaining(e -> map.put(e.getKey(), sorted(e.getValue())));
            return map;
        }
        if (node.isArray()) {
            List<Object> list = new ArrayList<>();
            node.forEach(child -> list.add(sorted(child)));
            return list;
        }
        if (node.isNull()) return null;
        if (node.isNumber()) return node.numberValue();
        if (node.isBoolean()) return node.booleanValue();
        return node.asText();
    }
}
