package dev.academicdrive.backend.security;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("native_oauth_codes")
public class NativeOAuthCode {
    @Id
    private String codeHash;

    private String codeChallenge;
    private String subject;
    private String email;
    private String name;
    private String picture;
    private boolean emailVerified;
    private String issuer;
    private List<String> audience;
    private String registrationId;
    private Instant issuedAt;
    private Instant tokenExpiresAt;
    @Indexed(name = "idx_native_oauth_code_expiration", expireAfter = "0s")
    private Instant expiresAt;

    protected NativeOAuthCode() {
    }

    public NativeOAuthCode(
            String codeHash,
            String codeChallenge,
            String subject,
            String email,
            String name,
            String picture,
            boolean emailVerified,
            String issuer,
            List<String> audience,
            String registrationId,
            Instant issuedAt,
            Instant tokenExpiresAt,
            Instant expiresAt) {
        this.codeHash = codeHash;
        this.codeChallenge = codeChallenge;
        this.subject = subject;
        this.email = email;
        this.name = name;
        this.picture = picture;
        this.emailVerified = emailVerified;
        this.issuer = issuer;
        this.audience = List.copyOf(audience);
        this.registrationId = registrationId;
        this.issuedAt = issuedAt;
        this.tokenExpiresAt = tokenExpiresAt;
        this.expiresAt = expiresAt;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public String getCodeChallenge() {
        return codeChallenge;
    }

    public String getSubject() {
        return subject;
    }

    public String getEmail() {
        return email;
    }

    public String getName() {
        return name;
    }

    public String getPicture() {
        return picture;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public String getIssuer() {
        return issuer;
    }

    public List<String> getAudience() {
        return audience;
    }

    public String getRegistrationId() {
        return registrationId;
    }

    public Instant getIssuedAt() {
        return issuedAt;
    }

    public Instant getTokenExpiresAt() {
        return tokenExpiresAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
