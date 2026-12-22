package com.seatsync.userservice.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seatsync.userservice.dto.AuthResponse;
import com.seatsync.userservice.dto.LoginRequest;
import com.seatsync.userservice.dto.RegisterRequest;
import com.seatsync.userservice.security.JwtTokenProvider;
import com.seatsync.userservice.security.RefreshCookie;
import com.seatsync.userservice.security.SessionAccess;
import com.seatsync.userservice.service.UserService;
import com.seatsync.userservice.service.PasswordResetService;
import com.seatsync.userservice.service.UserSessionService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;

@WebMvcTest(controllers = AuthController.class, properties = "seatsync.frontend-url=https://app.example.test")
@Import(RefreshCookie.class)
@AutoConfigureMockMvc(addFilters = false)
public class AuthControllerTests {
    private static final String FRONTEND_ORIGIN = "https://app.example.test";
    private static final String SESSION_ID = "session-id";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private UserService userService;

    @MockBean
    private PasswordResetService passwordReset;

    @MockBean
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private SessionAccess sessionAccess;

    @MockBean
    private UserSessionService sessions;

    @MockBean
    private UserDetailsService userDetailsService;

    @Test
    public void testRegister_InvalidPayload_ReturnsBadRequest() throws Exception {
        RegisterRequest request = new RegisterRequest();
        request.setName(""); // invalid: blank
        request.setEmail("invalid-email-format"); // invalid email
        request.setPassword("123"); // invalid: < 6 chars

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.name").value("Name is required"))
                .andExpect(jsonPath("$.email").value("Email must be valid"))
                .andExpect(jsonPath("$.password").value("Password must be at least 6 characters"));
    }

    @Test
    public void testLogin_InvalidPayload_ReturnsBadRequest() throws Exception {
        LoginRequest request = new LoginRequest();
        request.setEmail(""); // invalid
        request.setPassword(""); // invalid

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.email").value("Email is required"))
                .andExpect(jsonPath("$.password").value("Password is required"));
    }

    @Test
    void forgotPasswordReturnsAnEmptyAcceptedResponseForAnyValidAddress() throws Exception {
        for (String email : new String[]{"member@example.test", "unknown@example.test"}) {
            mockMvc.perform(post("/api/auth/forgot-password")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(java.util.Map.of("email", email))))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
            verify(passwordReset).requestReset(email);
        }
    }

    @Test
    void loginIssuesRefreshCookieWithNoRefreshCredentialInJson() throws Exception {
        when(userService.login(any(LoginRequest.class))).thenReturn(authResponse("initial-token"));

        mockMvc.perform(post("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"member@example.test","password":"valid-password"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("seatsync_refresh=initial-token"), containsString("Path=/api/auth"),
                        containsString("HttpOnly"), containsString("Secure"), containsString("SameSite=None"))))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.sessionId").value(SESSION_ID))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
    }

    @Test
    void refreshRotatesTheCookieAndLogoutClearsIt() throws Exception {
        when(sessions.refresh("initial-token", SESSION_ID)).thenReturn(authResponse("replacement-token"));

        mockMvc.perform(post("/api/auth/refresh")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .header(RefreshCookie.SESSION_HEADER, SESSION_ID)
                        .cookie(new Cookie(RefreshCookie.NAME, "initial-token")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("seatsync_refresh=replacement-token")))
                .andExpect(jsonPath("$.refreshToken").doesNotExist());

        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .header(RefreshCookie.SESSION_HEADER, SESSION_ID)
                        .cookie(new Cookie(RefreshCookie.NAME, "replacement-token")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("seatsync_refresh=; Path=/api/auth"), containsString("Max-Age=0"))));
        verify(sessions).logout("replacement-token", SESSION_ID);
    }

    @Test
    void refreshAndLogoutRejectRequestsWithoutTheTrustedOrigin() throws Exception {
        mockMvc.perform(post("/api/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "https://other.example.test")
                        .header(RefreshCookie.SESSION_HEADER, SESSION_ID)
                        .cookie(new Cookie(RefreshCookie.NAME, "initial-token")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/auth/logout")
                        .header(RefreshCookie.SESSION_HEADER, SESSION_ID)
                        .cookie(new Cookie(RefreshCookie.NAME, "initial-token")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(sessions);
    }

    @Test
    void refreshDoesNotAcceptARefreshTokenInJson() throws Exception {
        when(sessions.refresh(null, SESSION_ID)).thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED));

        mockMvc.perform(post("/api/auth/refresh")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .header(RefreshCookie.SESSION_HEADER, SESSION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"initial-token"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    private static AuthResponse authResponse(String refreshToken) {
        AuthResponse response = AuthResponse.builder().accessToken("access-token").refreshToken(refreshToken).build();
        response.setSessionId(SESSION_ID);
        response.setSessionExpiresAt(Instant.now().plusSeconds(1000));
        return response;
    }
}
