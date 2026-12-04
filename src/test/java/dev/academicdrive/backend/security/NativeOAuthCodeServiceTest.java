package dev.academicdrive.backend.security;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class NativeOAuthCodeServiceTest {
    private final MongoTemplate mongoTemplate = org.mockito.Mockito.mock(MongoTemplate.class);
    private final NativeOAuthCodeService service = new NativeOAuthCodeService(mongoTemplate);

    @Test
    void doesNotConsumeCodeWhenVerifierDoesNotMatch() throws Exception {
        String verifier = "v".repeat(43);
        NativeOAuthCode stored = code(challenge(verifier));
        when(mongoTemplate.findOne(any(Query.class), eq(NativeOAuthCode.class))).thenReturn(stored);

        assertNull(service.consumeCode("a".repeat(43), "w".repeat(43)));
        verify(mongoTemplate, never()).findAndRemove(any(Query.class), eq(NativeOAuthCode.class));
    }

    @Test
    void consumesMatchingPkceCodeOnce() throws Exception {
        String verifier = "v".repeat(43);
        NativeOAuthCode stored = code(challenge(verifier));
        when(mongoTemplate.findOne(any(Query.class), eq(NativeOAuthCode.class))).thenReturn(stored);
        when(mongoTemplate.findAndRemove(any(Query.class), eq(NativeOAuthCode.class)))
                .thenReturn(stored)
                .thenReturn(null);

        assertSame(stored, service.consumeCode("a".repeat(43), verifier));
        assertNull(service.consumeCode("a".repeat(43), verifier));
    }

    @Test
    void rejectsMalformedCodesBeforeDatabaseAccess() {
        assertNull(service.consumeCode("short", "v".repeat(43)));
        verify(mongoTemplate, never()).findOne(any(Query.class), eq(NativeOAuthCode.class));
    }

    private static NativeOAuthCode code(String codeChallenge) {
        Instant now = Instant.now();
        return new NativeOAuthCode(
                "hash",
                codeChallenge,
                "google-subject",
                "person@example.com",
                "Person",
                null,
                true,
                "https://accounts.google.com",
                List.of("client-id"),
                "google",
                now,
                now.plusSeconds(600),
                now.plusSeconds(120));
    }

    private static String challenge(String verifier) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(verifier.getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
