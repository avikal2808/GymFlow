package com.gymflow.backend.security;

import com.gymflow.backend.service.WhatsAppWebhookService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Verifies Meta's HMAC on inbound WhatsApp webhook POSTs before the body is
 * parsed, then replays the body downstream. Applied only to the webhook path.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class WebhookSignatureFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(WebhookSignatureFilter.class);

    public static final String SIGNATURE_HEADER = "X-Hub-Signature-256";
    private static final String WEBHOOK_PATH = "/api/webhooks/whatsapp";

    private final WhatsAppWebhookService webhookService;

    public WebhookSignatureFilter(WhatsAppWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equalsIgnoreCase(request.getMethod())
                && WEBHOOK_PATH.equals(request.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        log.debug("Verifying WhatsApp webhook signature");
        byte[] body = request.getInputStream().readAllBytes();
        String signature = request.getHeader(SIGNATURE_HEADER);
        if (!webhookService.verifySignature(body, signature)) {
            SecurityErrorWriter.write(request, response, HttpServletResponse.SC_UNAUTHORIZED,
                    "INVALID_WEBHOOK_SIGNATURE", "The WhatsApp webhook signature is missing or invalid");
            return;
        }
        chain.doFilter(new CachedBodyHttpServletRequest(request, body), response);
    }
}
