package dev.academicdrive.backend.security;

import dev.academicdrive.backend.config.GoogleAuthorizationRequestResolver.NativeOAuthRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

@Service
public class NativeOAuthCodeService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final long CODE_LIFETIME_SECONDS = 120;

    private final MongoTemplate mongoTemplate;

    public NativeOAuthCodeService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    public String issueCode(
            NativeOAuthRequest nativeRequest,
            org.springframework.security.oauth2.core.oidc.user.OidcUser user,
            String registrationId) {
        String code = randomToken(32);
        var idToken = user.getIdToken();
        mongoTemplate.insert(new NativeOAuthCode(
                hash(code),
                nativeRequest.codeChallenge(),
                user.getSubject(),
                user.getEmail(),
                user.getFullName(),
                user.getPicture(),
                Boolean.TRUE.equals(user.getClaim("email_verified")),
                idToken.getIssuer().toString(),
                idToken.getAudience(),
                registrationId,
                idToken.getIssuedAt(),
                idToken.getExpiresAt(),
                Instant.now().plusSeconds(CODE_LIFETIME_SECONDS)));
        return code;
    }

    public NativeOAuthCode consumeCode(String code, String verifier) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{40,64}")
                || verifier == null || !verifier.matches("[A-Za-z0-9._~-]{43,128}")) {
            return null;
        }

        String codeHash = hash(code);
        Instant now = Instant.now();
        Query lookup = Query.query(Criteria.where("_id").is(codeHash).and("expiresAt").gt(now));
        NativeOAuthCode stored = mongoTemplate.findOne(lookup, NativeOAuthCode.class);
        if (stored == null || !constantTimeEquals(
                stored.getCodeChallenge(), challenge(verifier))) {
            return null;
        }

        Query consume = Query.query(Criteria.where("_id").is(codeHash)
                .and("codeChallenge").is(stored.getCodeChallenge())
                .and("expiresAt").gt(now));
        NativeOAuthCode removed = mongoTemplate.findAndRemove(consume, NativeOAuthCode.class);
        return removed == null ? null : removed;
    }

    private static String randomToken(int bytes) {
        byte[] value = new byte[bytes];
        RANDOM.nextBytes(value);
        return BASE64_URL.encodeToString(value);
    }

    private static String hash(String value) {
        try {
            return BASE64_URL.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required for native OAuth.", exception);
        }
    }

    private static String challenge(String verifier) {
        return hash(verifier);
    }

    private static boolean constantTimeEquals(String left, String right) {
        return left != null && right != null && MessageDigest.isEqual(
                left.getBytes(StandardCharsets.US_ASCII),
                right.getBytes(StandardCharsets.US_ASCII));
    }
}
