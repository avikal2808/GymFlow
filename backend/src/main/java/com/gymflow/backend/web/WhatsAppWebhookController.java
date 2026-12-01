package com.gymflow.backend.web;

import com.gymflow.backend.config.GymFlowProperties;
import com.gymflow.backend.service.WhatsAppWebhookService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Meta WhatsApp Cloud API webhook endpoints.
 *
 * <p>GET completes Meta's subscription handshake; POST receives delivery statuses.
 * Both are public but POST is protected by the signature filter.</p>
 */
@RestController
@RequestMapping("/api/webhooks/whatsapp")
public class WhatsAppWebhookController {

    private static final Logger log = LoggerFactory.getLogger(WhatsAppWebhookController.class);

    private final WhatsAppWebhookService webhookService;
    private final GymFlowProperties properties;

    public WhatsAppWebhookController(WhatsAppWebhookService webhookService, GymFlowProperties properties) {
        this.webhookService = webhookService;
        this.properties = properties;
    }

    @GetMapping(produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verify(
            @RequestParam(name = "hub.mode", required = false) String mode,
            @RequestParam(name = "hub.verify_token", required = false) String token,
            @RequestParam(name = "hub.challenge", required = false) String challenge) {
        String expected = properties.whatsapp().verifyToken();
        if ("subscribe".equals(mode) && expected != null && expected.equals(token)) {
            return ResponseEntity.ok(challenge == null ? "" : challenge);
        }
        return ResponseEntity.status(403).body("");
    }

    @PostMapping
    public ResponseEntity<String> receive(@RequestBody Map<String, Object> payload) {
        try {
            int processed = webhookService.handlePayload(payload);
            log.debug("Processed {} WhatsApp status update(s)", processed);
        } catch (RuntimeException ex) {
            // Always acknowledge to Meta; a 5xx would cause repeated retries of an
            // event we have already done our best to process.
            log.error("Failed to process WhatsApp webhook payload", ex);
        }
        return ResponseEntity.ok("EVENT_RECEIVED");
    }
}
