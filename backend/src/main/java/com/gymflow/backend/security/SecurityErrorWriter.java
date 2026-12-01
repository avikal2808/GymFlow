package com.gymflow.backend.security;

import com.gymflow.backend.config.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;

import java.io.IOException;
import java.time.Instant;

/**
 * Writes the same JSON error envelope from servlet filters, which run outside
 * Spring MVC's exception handling.
 */
public final class SecurityErrorWriter {

    private SecurityErrorWriter() {
    }

    public static void write(HttpServletRequest request, HttpServletResponse response, int status,
                             String code, String message) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        String body = "{\"timestamp\":\"" + Instant.now()
                + "\",\"status\":" + status
                + ",\"code\":\"" + escape(code)
                + "\",\"message\":\"" + escape(message)
                + "\",\"path\":\"" + escape(request.getRequestURI())
                + "\",\"requestId\":" + (requestId == null ? "null" : "\"" + escape(requestId) + "\"")
                + ",\"details\":[]}";
        response.getWriter().write(body);
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
