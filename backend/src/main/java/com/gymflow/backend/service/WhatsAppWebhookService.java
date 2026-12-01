package com.gymflow.backend.service;

import com.gymflow.backend.config.GymFlowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Verifies Meta's {@code X-Hub-Signature-256} HMAC and applies delivery-status
 * updates. The webhook payload only references provider message ids; it can never
 * select or mutate arbitrary tenant rows.
 */
@Service
public class WhatsAppWebhookService {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookService.class);

    private final NotificationService notificationService;
    private final String appSecret;

    public WhatsAppWebhookService(NotificationService notificationService, GymFlowProperties properties) {
        this.notificationService = notificationService;
        this.appSecret = properties.whatsapp().appSecret();
    }

    public boolean verifySignature(byte[] payload, String signatureHeader) {
        if (appSecret == null || appSecret.isBlank() || signatureHeader == null) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                    signatureHeader.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            log.error("Unable to verify WhatsApp webhook signature", ex);
            return false;
        }
    }

    /**
     * @return number of status entries processed
     */
    public int handlePayload(Map<String, Object> payload) {
        int processed = 0;
        for (Map<String, Object> entry : maps(payload.get("entry"))) {
            for (Map<String, Object> change : maps(entry.get("changes"))) {
                Map<String, Object> value = map(change.get("value"));
                if (value == null) {
                    continue;
                }
                for (Map<String, Object> status : maps(value.get("statuses"))) {
                    processed += handleStatus(status);
                }
            }
        }
        return processed;
    }

    private int handleStatus(Map<String, Object> status) {
        Object id = status.get("id");
        Object state = status.get("status");
        if (id == null || state == null) {
            return 0;
        }
        String error = firstError(status.get("errors"));
        Instant occurredAt = epochSeconds(status.get("timestamp"));
        notificationService.updateFromWebhook(String.valueOf(id), String.valueOf(state), error, occurredAt);
        return 1;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private static String firstError(Object errors) {
        List<Map<String, Object>> list = maps(errors);
        if (list.isEmpty()) {
            return null;
        }
        Map<String, Object> error = list.get(0);
        Object title = error.get("title");
        if (title != null) {
            return String.valueOf(title);
        }
        Object message = error.get("message");
        return message == null ? null : String.valueOf(message);
    }

    private static Instant epochSeconds(Object value) {
        if (value == null) {
            return Instant.now();
        }
        try {
            return Instant.ofEpochSecond(Long.parseLong(String.valueOf(value)));
        } catch (NumberFormatException ex) {
            return Instant.now();
        }
    }
}
