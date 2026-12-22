package com.seatsync.userservice.controller;

import com.seatsync.userservice.dto.AuthResponse;
import com.seatsync.userservice.dto.LoginRequest;
import com.seatsync.userservice.dto.RegisterRequest;
import com.seatsync.userservice.dto.UserResponse;
import com.seatsync.userservice.dto.ForgotPasswordRequest;
import com.seatsync.userservice.dto.ResetPasswordRequest;
import com.seatsync.userservice.security.RefreshCookie;
import com.seatsync.userservice.service.UserService;
import com.seatsync.userservice.service.PasswordResetService;
import com.seatsync.userservice.service.UserSessionService;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.TransactionException;
import jakarta.validation.Valid;

import com.seatsync.userservice.model.UserActivity;
import java.util.List;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final PasswordResetService passwordReset;
    private final UserSessionService sessions;
    private final RefreshCookie refreshCookie;

    public AuthController(UserService userService, PasswordResetService passwordReset, UserSessionService sessions,
                          RefreshCookie refreshCookie) {
        this.userService = userService;
        this.passwordReset = passwordReset;
        this.sessions = sessions;
        this.refreshCookie = refreshCookie;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                                 @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin) {
        refreshCookie.requireTrustedOrigin(origin);
        return authenticated(userService.register(request));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request,
                                              @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin) {
        refreshCookie.requireTrustedOrigin(origin);
        return authenticated(userService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@CookieValue(value = RefreshCookie.NAME, required = false) String token,
                                                @RequestHeader(value = RefreshCookie.SESSION_HEADER, required = false) String sessionId,
                                                @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin) {
        refreshCookie.requireTrustedOrigin(origin);
        return authenticated(sessions.refresh(token, sessionId));
    }

    @GetMapping("/profile")
    public ResponseEntity<UserResponse> profile(Authentication authentication) {
        if (authentication == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(userService.getProfile(authentication.getName()));
    }

    @GetMapping("/activities")
    public ResponseEntity<List<UserActivity>> getActivities(Authentication authentication) {
        if (authentication == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(userService.getUserActivities(authentication.getName()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(value = RefreshCookie.NAME, required = false) String token,
                                       @RequestHeader(value = RefreshCookie.SESSION_HEADER, required = false) String sessionId,
                                       @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin) {
        refreshCookie.requireTrustedOrigin(origin);
        sessions.logout(token, sessionId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.clear().toString())
                .build();
    }

    private ResponseEntity<AuthResponse> authenticated(AuthResponse response) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE,
                        refreshCookie.issue(response.getRefreshToken(), response.getSessionExpiresAt()).toString())
                .body(response);
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<Void> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        try {
            passwordReset.requestReset(request.getEmail());
        } catch (DataAccessException | TransactionException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    public ResponseEntity<Void> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordReset.resetPassword(request.getToken(), request.getNewPassword());
        return ResponseEntity.ok().build();
    }
}
