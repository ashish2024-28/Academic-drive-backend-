package dev.academicdrive.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;

@Component
public class GoogleAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {
    private static final String FRONTEND_ORIGIN_SESSION_PREFIX = "academic-drive.oauth.frontend-origin.";
    private static final String NATIVE_REDIRECT_SESSION_PREFIX = "academic-drive.oauth.native-redirect.";
    private static final String NATIVE_CHALLENGE_SESSION_PREFIX = "academic-drive.oauth.native-challenge.";
    private static final String NATIVE_STATE_SESSION_PREFIX = "academic-drive.oauth.native-state.";

    private final DefaultOAuth2AuthorizationRequestResolver delegate;
    private final List<String> allowedFrontendOrigins;
    private final String nativeRedirectUri;

    @Autowired
    public GoogleAuthorizationRequestResolver(
            ClientRegistrationRepository registrations,
            @Value("${app.frontend-origin}") String frontendOrigins,
            @Value("${app.native-redirect-uri:com.academicdrive.app://auth/callback}") String nativeRedirectUri) {
        delegate = new DefaultOAuth2AuthorizationRequestResolver(
                registrations, "/oauth2/authorization");
        delegate.setAuthorizationRequestCustomizer(
                OAuth2AuthorizationRequestCustomizers.withPkce());
        allowedFrontendOrigins = Arrays.stream(frontendOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        this.nativeRedirectUri = nativeRedirectUri;
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean offlineAuthorization = path.endsWith("/google-drive");
        String registrationId = offlineAuthorization ? "google-drive" : "google";
        return rememberFrontendOrigin(
                request,
                addOfflineAccess(delegate.resolve(request), offlineAuthorization),
                registrationId);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        return rememberFrontendOrigin(
                request,
                addOfflineAccess(
                        delegate.resolve(request, clientRegistrationId),
                        "google-drive".equals(clientRegistrationId)),
                clientRegistrationId);
    }

    public String consumeFrontendOrigin(
            HttpServletRequest request,
            String registrationId,
            String fallbackOrigin) {
        HttpSession session = request.getSession(false);
        if (session == null) return fallbackOrigin;

        String attributeName = FRONTEND_ORIGIN_SESSION_PREFIX + registrationId;
        Object origin = session.getAttribute(attributeName);
        session.removeAttribute(attributeName);
        return origin instanceof String value && allowedFrontendOrigins.contains(value)
                ? value
                : fallbackOrigin;
    }

    public NativeOAuthRequest consumeNativeOAuthRequest(
            HttpServletRequest request, String registrationId) {
        HttpSession session = request.getSession(false);
        if (session == null) return null;

        String redirectKey = NATIVE_REDIRECT_SESSION_PREFIX + registrationId;
        String challengeKey = NATIVE_CHALLENGE_SESSION_PREFIX + registrationId;
        String stateKey = NATIVE_STATE_SESSION_PREFIX + registrationId;
        Object redirectUri = session.getAttribute(redirectKey);
        Object challenge = session.getAttribute(challengeKey);
        Object state = session.getAttribute(stateKey);
        session.removeAttribute(redirectKey);
        session.removeAttribute(challengeKey);
        session.removeAttribute(stateKey);

        if (nativeRedirectUri.equals(redirectUri)
                && challenge instanceof String challengeValue
                && challengeValue.matches("[A-Za-z0-9_-]{43,128}")
                && state instanceof String stateValue
                && stateValue.matches("[A-Za-z0-9_-]{16,128}")) {
            return new NativeOAuthRequest(nativeRedirectUri, challengeValue, stateValue);
        }
        return null;
    }

    private OAuth2AuthorizationRequest rememberFrontendOrigin(
            HttpServletRequest request,
            OAuth2AuthorizationRequest authorizationRequest,
            String registrationId) {
        if (authorizationRequest == null) return null;

        HttpSession session = request.getSession(true);
        String attributeName = FRONTEND_ORIGIN_SESSION_PREFIX + registrationId;
        String requestedOrigin = request.getParameter("frontend_origin");
        if (requestedOrigin != null && allowedFrontendOrigins.contains(requestedOrigin)) {
            session.setAttribute(attributeName, requestedOrigin);
        } else {
            session.removeAttribute(attributeName);
        }

        String nativeRedirectKey = NATIVE_REDIRECT_SESSION_PREFIX + registrationId;
        String nativeChallengeKey = NATIVE_CHALLENGE_SESSION_PREFIX + registrationId;
        String nativeStateKey = NATIVE_STATE_SESSION_PREFIX + registrationId;
        String requestedRedirectUri = request.getParameter("native_redirect");
        String codeChallenge = request.getParameter("code_challenge");
        String state = request.getParameter("state");
        if (nativeRedirectUri.equals(requestedRedirectUri)
                && codeChallenge != null
                && codeChallenge.matches("[A-Za-z0-9_-]{43,128}")
                && state != null
                && state.matches("[A-Za-z0-9_-]{16,128}")) {
            session.setAttribute(nativeRedirectKey, nativeRedirectUri);
            session.setAttribute(nativeChallengeKey, codeChallenge);
            session.setAttribute(nativeStateKey, state);
        } else {
            session.removeAttribute(nativeRedirectKey);
            session.removeAttribute(nativeChallengeKey);
            session.removeAttribute(nativeStateKey);
        }
        return authorizationRequest;
    }

    public record NativeOAuthRequest(String redirectUri, String codeChallenge, String state) {
    }

    private OAuth2AuthorizationRequest addOfflineAccess(
            OAuth2AuthorizationRequest authorizationRequest, boolean offlineAuthorization) {
        if (authorizationRequest == null || !offlineAuthorization) {
            return authorizationRequest;
        }
        Map<String, Object> parameters = new HashMap<>(authorizationRequest.getAdditionalParameters());
        parameters.put("access_type", "offline");
        parameters.put("prompt", "consent");
        return OAuth2AuthorizationRequest.from(authorizationRequest)
                .additionalParameters(parameters)
                .build();
    }
}
