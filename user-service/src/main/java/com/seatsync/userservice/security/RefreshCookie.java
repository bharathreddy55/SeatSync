package com.seatsync.userservice.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@Component
public class RefreshCookie {
    public static final String NAME = "seatsync_refresh";
    public static final String SESSION_HEADER = "X-SeatSync-Session";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");
    private final String frontendOrigin;
    private final boolean secure;

    public RefreshCookie(@Value("${seatsync.frontend-url}") String frontendUrl) {
        URI origin = URI.create(frontendUrl.strip());
        String scheme = origin.getScheme();
        String host = origin.getHost();
        String path = origin.getRawPath();
        int port = origin.getPort();
        this.secure = "https".equalsIgnoreCase(scheme);
        if (host == null || (!secure && !("http".equalsIgnoreCase(scheme)
                && LOCAL_HOSTS.contains(host.toLowerCase(Locale.ROOT))))
                || origin.getRawUserInfo() != null || origin.getRawQuery() != null || origin.getRawFragment() != null
                || !(path.isEmpty() || "/".equals(path)) || port == 0 || port > 65535) {
            throw new IllegalArgumentException("SEATSYNC_FRONTEND_URL must be an HTTPS frontend origin or a loopback HTTP origin.");
        }
        String explicitPort = port == -1 || port == (secure ? 443 : 80) ? "" : ":" + port;
        this.frontendOrigin = scheme.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT) + explicitPort;
    }

    public void requireTrustedOrigin(String origin) {
        if (!frontendOrigin.equals(origin)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Untrusted frontend origin.");
        }
    }

    public ResponseCookie issue(String token, Instant expiresAt) {
        Duration remaining = Duration.between(Instant.now(), expiresAt);
        return cookie(token, remaining.isNegative() ? Duration.ZERO : remaining);
    }

    public ResponseCookie clear() {
        return cookie("", Duration.ZERO);
    }

    private ResponseCookie cookie(String value, Duration lifetime) {
        return ResponseCookie.from(NAME, value)
                .path("/api/auth")
                .httpOnly(true)
                .secure(secure)
                .sameSite(secure ? "None" : "Lax")
                .maxAge(lifetime)
                .build();
    }
}
