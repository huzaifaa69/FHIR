package com.fhirplatform.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhirplatform.security.dto.LoginRequest;
import com.fhirplatform.security.dto.RegisterRequest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class SecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RoleRepository roleRepository;

    @BeforeEach
    void setup() {
        if (roleRepository.findByName("USER").isEmpty()) {
            roleRepository.save(new Role("USER", "Default unprivileged user"));
        }
        if (roleRepository.findByName("STAFF").isEmpty()) {
            roleRepository.save(new Role("STAFF", "Support staff"));
        }
    }

    @Test
    void unauthenticatedRequestToSecuredEndpointReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void mutatingRequestWithoutCsrfTokenIsRejectedWith403() throws Exception {
        LoginRequest loginReq = new LoginRequest("nobody@example.com", "SomePassword123!");
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isForbidden());
    }

    @Test
    void fullCookieBasedAuthCsrfRefreshRotationAndLogoutFlow() throws Exception {
        String email = "testuser_" + UUID.randomUUID() + "@example.com";
        String password = "SecurePassword123!";

        // 0. Obtain SPA CSRF cookie from /api/auth/csrf
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();
        assertThat(xsrfCookie.getValue()).isNotBlank();
        String csrfToken = xsrfCookie.getValue();

        // 1. Register using real XSRF-TOKEN cookie + X-XSRF-TOKEN header
        RegisterRequest registerReq = new RegisterRequest(email, password, "Test", "User");
        MvcResult registerResult = mockMvc.perform(post("/api/auth/register")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(registerReq)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.idleTimeoutMinutes").value(15))
                .andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.user.roles[0]").value("USER"))
                .andReturn();

        List<String> registerSetCookies = registerResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertAuthCookieAttributes(registerSetCookies);

        // 2. Login sets HttpOnly, Secure, SameSite=Strict access_token & refresh_token cookies
        LoginRequest loginReq = new LoginRequest(email, password);
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn();

        List<String> loginSetCookies = loginResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertAuthCookieAttributes(loginSetCookies);
        Cookie accessCookie = loginResult.getResponse().getCookie(AuthCookieService.ACCESS_TOKEN_COOKIE);
        Cookie refreshCookie = loginResult.getResponse().getCookie(AuthCookieService.REFRESH_TOKEN_COOKIE);
        assertThat(accessCookie).isNotNull();
        assertThat(refreshCookie).isNotNull();

        // 3. Access secured endpoint using ONLY the HttpOnly cookie (no Authorization header)
        //    and verify stateless JWT auth does NOT wipe/rotate the existing XSRF-TOKEN cookie.
        MvcResult meResult = mockMvc.perform(get("/api/auth/me").cookie(accessCookie, xsrfCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();
        assertThat(meResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(h -> h.startsWith("XSRF-TOKEN="));

        // 3b. Mismatched X-XSRF-TOKEN header on a mutating request is rejected with 403
        mockMvc.perform(post("/api/auth/logout")
                        .cookie(accessCookie, refreshCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", "wrong-csrf-token"))
                .andExpect(status().isForbidden());

        // 4. Verify newly registered USER has no clinical access
        mockMvc.perform(get("/api/patients").cookie(accessCookie))
                .andExpect(status().isForbidden());

        // 5. Refresh rotates both access_token and refresh_token cookies via refresh_token cookie
        MvcResult refreshResult = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(refreshCookie, xsrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                .andExpect(jsonPath("$.user.email").value(email))
                .andReturn();

        Cookie rotatedAccess = refreshResult.getResponse().getCookie(AuthCookieService.ACCESS_TOKEN_COOKIE);
        Cookie rotatedRefresh = refreshResult.getResponse().getCookie(AuthCookieService.REFRESH_TOKEN_COOKIE);
        assertThat(rotatedAccess).isNotNull();
        assertThat(rotatedRefresh).isNotNull();
        assertThat(rotatedRefresh.getValue()).isNotEqualTo(refreshCookie.getValue());

        // 6. Rotated access cookie authenticates cleanly
        mockMvc.perform(get("/api/auth/me").cookie(rotatedAccess))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));

        // 7. Logout clears both HttpOnly cookies (Max-Age=0)
        MvcResult logoutResult = mockMvc.perform(post("/api/auth/logout")
                        .cookie(rotatedAccess, rotatedRefresh, xsrfCookie)
                        .header("X-XSRF-TOKEN", csrfToken))
                .andExpect(status().isNoContent())
                .andReturn();

        List<String> logoutCookies = logoutResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(logoutCookies)
                .anyMatch(h -> h.startsWith("access_token=;") && h.contains("Max-Age=0") && h.contains("HttpOnly"));
        assertThat(logoutCookies)
                .anyMatch(h -> h.startsWith("refresh_token=;") && h.contains("Max-Age=0") && h.contains("HttpOnly"));
    }

    @Test
    void invalidCredentialsReturns401() throws Exception {
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        Cookie xsrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");
        assertThat(xsrfCookie).isNotNull();

        LoginRequest loginReq = new LoginRequest("nonexistent@example.com", "wrongpass");
        mockMvc.perform(post("/api/auth/login")
                        .cookie(xsrfCookie)
                        .header("X-XSRF-TOKEN", xsrfCookie.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginReq)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidJwtReturns401() throws Exception {
        mockMvc.perform(get("/api/auth/me")
                        .cookie(new Cookie(AuthCookieService.ACCESS_TOKEN_COOKIE, "invalid.token.string"))
                        .header("Origin", "http://localhost:5173"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    private void assertAuthCookieAttributes(List<String> setCookieHeaders) {
        assertThat(setCookieHeaders)
                .anyMatch(h -> h.startsWith("access_token=")
                        && h.contains("HttpOnly")
                        && h.contains("Secure")
                        && h.contains("SameSite=Strict")
                        && h.contains("Path=/"));
        assertThat(setCookieHeaders)
                .anyMatch(h -> h.startsWith("refresh_token=")
                        && h.contains("HttpOnly")
                        && h.contains("Secure")
                        && h.contains("SameSite=Strict")
                        && h.contains("Path=/api/auth"));
    }
}
