package com.seatsync.notificationservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Component
public class PasswordResetLinkFactory {
    private final String resetPage;

    public PasswordResetLinkFactory(@Value("${seatsync.frontend-url}") String frontendUrl) {
        URI origin;
        try {
            origin = URI.create(frontendUrl.strip());
        } catch (IllegalArgumentException ex) {
            throw invalidFrontendUrl();
        }
        String path = origin.getRawPath();
        int port = origin.getPort();
        if (!("http".equalsIgnoreCase(origin.getScheme()) || "https".equalsIgnoreCase(origin.getScheme()))
                || origin.getHost() == null || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                || origin.getRawFragment() != null || !(path.isEmpty() || "/".equals(path))
                || port == 0 || port > 65535) {
            throw invalidFrontendUrl();
        }
        this.resetPage = origin.resolve("/reset-password").toASCIIString();
    }

    public String forToken(String token) {
        return resetPage + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    private static IllegalArgumentException invalidFrontendUrl() {
        return new IllegalArgumentException("SEATSYNC_FRONTEND_URL must be an HTTP or HTTPS frontend origin, without a path, query, fragment, or credentials.");
    }
}
