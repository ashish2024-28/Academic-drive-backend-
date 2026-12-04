package dev.academicdrive.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.context.SecurityContextRepository;

class NativeOAuthControllerTest {
    private final NativeOAuthCodeService codes = org.mockito.Mockito.mock(NativeOAuthCodeService.class);
    private final SecurityContextRepository contexts = org.mockito.Mockito.mock(SecurityContextRepository.class);
    private final NativeOAuthController controller = new NativeOAuthController(codes, contexts);

    @AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test
    void exchangesNativeCodeForAuthenticatedBackendSession() {
        Instant issuedAt = Instant.now();
        NativeOAuthCode code = new NativeOAuthCode(
                "hash",
                "challenge",
                "google-subject",
                "person@example.com",
                "Person",
                null,
                true,
                "https://accounts.google.com",
                List.of("client-id"),
                "google",
                issuedAt,
                issuedAt.plusSeconds(600),
                issuedAt.plusSeconds(120));
        when(codes.consumeCode("a".repeat(43), "v".repeat(43))).thenReturn(code);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = controller.exchange(
                new NativeOAuthController.NativeCodeExchangeRequest(
                        "a".repeat(43), "v".repeat(43)),
                request,
                response);

        assertEquals(204, result.getStatusCode().value());
        ArgumentCaptor<SecurityContext> contextCaptor = ArgumentCaptor.forClass(SecurityContext.class);
        verify(contexts).saveContext(
                contextCaptor.capture(),
                any(HttpServletRequest.class),
                any(HttpServletResponse.class));
        OAuth2AuthenticationToken authentication = assertInstanceOf(
                OAuth2AuthenticationToken.class, contextCaptor.getValue().getAuthentication());
        assertEquals("google-subject", authentication.getName());
        assertEquals("google", authentication.getAuthorizedClientRegistrationId());
    }

    @Test
    void rejectsInvalidNativeCode() {
        when(codes.consumeCode(any(), any())).thenReturn(null);

        org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> controller.exchange(
                        new NativeOAuthController.NativeCodeExchangeRequest(
                                "a".repeat(43), "v".repeat(43)),
                        new MockHttpServletRequest(),
                        new MockHttpServletResponse()));
    }
}
