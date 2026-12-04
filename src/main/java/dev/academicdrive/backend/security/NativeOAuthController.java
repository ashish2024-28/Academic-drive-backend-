package dev.academicdrive.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth/native")
public class NativeOAuthController {
    private final NativeOAuthCodeService codes;
    private final SecurityContextRepository securityContextRepository;

    public NativeOAuthController(
            NativeOAuthCodeService codes,
            SecurityContextRepository securityContextRepository) {
        this.codes = codes;
        this.securityContextRepository = securityContextRepository;
    }

    @PostMapping("/exchange")
    public ResponseEntity<Void> exchange(
            @Valid @RequestBody NativeCodeExchangeRequest request,
            HttpServletRequest servletRequest,
            HttpServletResponse servletResponse) {
        NativeOAuthCode code = codes.consumeCode(request.code(), request.verifier());
        if (code == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Native sign-in code is invalid or expired.");
        }

        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", code.getIssuer());
        claims.put("sub", code.getSubject());
        claims.put("aud", code.getAudience());
        claims.put("iat", code.getIssuedAt());
        claims.put("exp", code.getTokenExpiresAt());
        claims.put("email", code.getEmail());
        claims.put("email_verified", code.isEmailVerified());
        if (code.getName() != null) claims.put("name", code.getName());
        if (code.getPicture() != null) claims.put("picture", code.getPicture());

        OidcIdToken idToken = new OidcIdToken(
                "native-handoff", code.getIssuedAt(), code.getTokenExpiresAt(), claims);
        OidcUserAuthority authority = new OidcUserAuthority(idToken);
        DefaultOidcUser principal = new DefaultOidcUser(
                List.of(authority), idToken, "sub");
        OAuth2AuthenticationToken authentication = new OAuth2AuthenticationToken(
                principal, principal.getAuthorities(), code.getRegistrationId());

        if (servletRequest.getSession(false) != null) {
            servletRequest.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, servletRequest, servletResponse);
        return ResponseEntity.noContent().build();
    }

    public record NativeCodeExchangeRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(min = 43, max = 128) String verifier) {
    }
}
