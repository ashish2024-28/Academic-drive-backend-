package dev.academicdrive.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.csrf.DefaultCsrfToken;

class SpaCsrfTokenRequestHandlerTest {
    private static final String HEADER_NAME = "X-XSRF-TOKEN";
    private static final String TOKEN = "csrf-token-for-cross-origin-client";

    private final SpaCsrfTokenRequestHandler handler = new SpaCsrfTokenRequestHandler();
    private final DefaultCsrfToken csrfToken = new DefaultCsrfToken(HEADER_NAME, "_csrf", TOKEN);

    @Test
    void acceptsTheRawCookieTokenSentBySameOriginClients() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HEADER_NAME, TOKEN);

        assertEquals(TOKEN, handler.resolveCsrfTokenValue(request, csrfToken));
    }

    @Test
    void unmasksTheTokenReturnedToCrossOriginClients() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HEADER_NAME, maskedToken(TOKEN));

        assertEquals(TOKEN, handler.resolveCsrfTokenValue(request, csrfToken));
    }

    @Test
    void rejectsAnInvalidHeaderToken() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HEADER_NAME, "invalid-csrf-token");

        assertNull(handler.resolveCsrfTokenValue(request, csrfToken));
    }

    private static String maskedToken(String token) {
        byte[] raw = token.getBytes(StandardCharsets.UTF_8);
        byte[] mask = new byte[raw.length];
        Arrays.fill(mask, (byte) 0x5a);
        byte[] masked = new byte[raw.length * 2];
        for (int index = 0; index < raw.length; index++) {
            masked[index] = mask[index];
            masked[index + raw.length] = (byte) (mask[index] ^ raw[index]);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(masked);
    }
}
