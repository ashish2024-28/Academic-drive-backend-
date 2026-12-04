
package dev.academicdrive.backend.config;

import dev.academicdrive.backend.auth.GoogleProfileOidcUserService;
import dev.academicdrive.backend.drive.GoogleDriveConnectionService;
import dev.academicdrive.backend.security.EncryptedAuthorizedClientService;
import dev.academicdrive.backend.security.NativeOAuthCodeService;
import dev.academicdrive.backend.security.SpaCsrfTokenRequestHandler;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

@Configuration
public class SecurityConfig {
    private List<String> parseFrontendOrigins(String frontendOrigins) {
        return Arrays.stream(frontendOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
    }

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            GoogleAuthorizationRequestResolver authorizationRequestResolver,
            GoogleProfileOidcUserService oidcUserService,
            EncryptedAuthorizedClientService authorizedClientService,
            GoogleDriveConnectionService driveConnectionService,
            NativeOAuthCodeService nativeOAuthCodeService,
            SecurityContextRepository securityContextRepository,
            @Value("${app.frontend-origin}") String frontendOrigins,
            @Value("${app.csrf-cookie-domain:}") String csrfCookieDomain,
            @Value("${server.servlet.session.cookie.secure:true}") boolean secureCookie,
            @Value("${server.servlet.session.cookie.same-site:Lax}") String sameSite
    ) throws Exception {

        List<String> allowedFrontendOrigins = parseFrontendOrigins(frontendOrigins);

        // The first frontend origin remains the safe fallback for older clients.
        String frontendOrigin = allowedFrontendOrigins.get(0);

        CookieCsrfTokenRepository csrfTokenRepository =
                CookieCsrfTokenRepository.withHttpOnlyFalse();

        csrfTokenRepository.setCookieCustomizer(cookie -> {
            cookie.path("/")
                    .secure(secureCookie)
                    .sameSite(sameSite)
                    .httpOnly(false);

            if (!csrfCookieDomain.isBlank()) {
                cookie.domain(csrfCookieDomain);
            }
        });

        http
                .cors(Customizer.withDefaults())
                .securityContext(securityContext ->
                        securityContext.securityContextRepository(securityContextRepository))

                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler())
                )

                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/native/exchange").permitAll()
                        .requestMatchers("/oauth2/**", "/login/**", "/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll()
                )

                .exceptionHandling(exceptions -> exceptions
                        .defaultAuthenticationEntryPointFor(
                                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                                PathPatternRequestMatcher.withDefaults().matcher("/api/**")
                        )
                )

                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(endpoint ->
                                endpoint.authorizationRequestResolver(authorizationRequestResolver)
                        )
                        .authorizedClientService(authorizedClientService)
                        .userInfoEndpoint(userInfo ->
                                userInfo.oidcUserService(oidcUserService)
                        )
                        .successHandler((request, response, authentication) -> {
                            String registrationId = authentication instanceof OAuth2AuthenticationToken oauthToken
                                    ? oauthToken.getAuthorizedClientRegistrationId()
                                    : "google";
                            GoogleAuthorizationRequestResolver.NativeOAuthRequest nativeRequest =
                                    authorizationRequestResolver.consumeNativeOAuthRequest(
                                            request, registrationId);
                            String redirectOrigin = authorizationRequestResolver.consumeFrontendOrigin(
                                    request, registrationId, frontendOrigin);
                            if (authentication instanceof OAuth2AuthenticationToken oauthToken
                                    && EncryptedAuthorizedClientService.GOOGLE_DRIVE_REGISTRATION_ID
                                    .equals(oauthToken.getAuthorizedClientRegistrationId())) {

                                try {
                                    if (!(oauthToken.getPrincipal() instanceof OidcUser oidcUser)) {
                                        redirectOAuthResult(
                                                response, nativeRequest, redirectOrigin, "drive=setup_failed");
                                        return;
                                    }

                                    driveConnectionService.getStatus(oauthToken, oidcUser);

                                    if (nativeRequest == null) {
                                        response.sendRedirect(redirectOrigin + "?drive=connected");
                                    } else {
                                        String code = nativeOAuthCodeService.issueCode(
                                                nativeRequest, oidcUser, registrationId);
                                        redirectOAuthResult(
                                                response, nativeRequest, redirectOrigin, "drive=connected", code);
                                    }

                                } catch (OAuth2AuthorizationException
                                         | RestClientResponseException
                                         | ResponseStatusException exception) {

                                    redirectOAuthResult(
                                            response, nativeRequest, redirectOrigin, "drive=setup_failed");
                                }

                                return;
                            }

                            if (nativeRequest == null) {
                                response.sendRedirect(redirectOrigin + "?auth=success");
                            } else if (authentication instanceof OAuth2AuthenticationToken oauthToken
                                    && oauthToken.getPrincipal() instanceof OidcUser oidcUser) {
                                String code = nativeOAuthCodeService.issueCode(
                                        nativeRequest, oidcUser, registrationId);
                                redirectOAuthResult(
                                        response, nativeRequest, redirectOrigin, "auth=success", code);
                            } else {
                                redirectOAuthResult(
                                        response, nativeRequest, redirectOrigin, "auth=failed");
                            }
                        })
                        .failureHandler((request, response, exception) -> {
                            String registrationId = request.getRequestURI().endsWith("/google-drive")
                                    ? EncryptedAuthorizedClientService.GOOGLE_DRIVE_REGISTRATION_ID
                                    : "google";
                            GoogleAuthorizationRequestResolver.NativeOAuthRequest nativeRequest =
                                    authorizationRequestResolver.consumeNativeOAuthRequest(
                                            request, registrationId);
                            String redirectOrigin = authorizationRequestResolver.consumeFrontendOrigin(
                                    request, registrationId, frontendOrigin);
                            String result = "google-drive".equals(registrationId)
                                    ? "drive=setup_failed"
                                    : "auth=failed";
                            redirectOAuthResult(response, nativeRequest, redirectOrigin, result);
                        })
                )

                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("ACADEMICDRIVE_SESSION")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                );

        return http.build();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    private static void redirectOAuthResult(
            jakarta.servlet.http.HttpServletResponse response,
            GoogleAuthorizationRequestResolver.NativeOAuthRequest nativeRequest,
            String frontendOrigin,
            String result) throws java.io.IOException {
        redirectOAuthResult(response, nativeRequest, frontendOrigin, result, null);
    }

    private static void redirectOAuthResult(
            jakarta.servlet.http.HttpServletResponse response,
            GoogleAuthorizationRequestResolver.NativeOAuthRequest nativeRequest,
            String frontendOrigin,
            String result,
            String code) throws java.io.IOException {
        if (nativeRequest == null) {
            response.sendRedirect(frontendOrigin + "?" + result);
            return;
        }

        UriComponentsBuilder redirect = UriComponentsBuilder
                .fromUriString(nativeRequest.redirectUri())
                .queryParam("state", nativeRequest.state());
        if (code != null) {
            redirect.queryParam(
                    result.substring(0, result.indexOf('=')),
                    result.substring(result.indexOf('=') + 1));
            redirect.queryParam("code", code);
        } else {
            redirect.queryParam(
                    "error",
                    result.startsWith("drive=") ? "drive_failed" : "auth_failed");
        }
        response.sendRedirect(redirect.build().encode().toUriString());
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.frontend-origin}") String frontendOrigins
    ) {

        CorsConfiguration configuration = new CorsConfiguration();

        // Allow multiple frontend origins.
        configuration.setAllowedOrigins(parseFrontendOrigins(frontendOrigins));

        configuration.setAllowedMethods(List.of(
                "GET",
                "POST",
                "PATCH",
                "DELETE",
                "OPTIONS"
        ));

        configuration.setAllowedHeaders(List.of(
                "Content-Type",
                "X-XSRF-TOKEN",
                "X-Upload-Content-Type",
                "X-Upload-Content-Length"
        ));

        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/**", configuration);

        return source;
    }

    @Bean
    @Primary
    OAuth2AuthorizedClientManager authorizedClientManager(
            ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientService authorizedClientService
    ) {

        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(
                        registrations,
                        authorizedClientService
                );

        manager.setAuthorizedClientProvider(
                OAuth2AuthorizedClientProviderBuilder.builder()
                        .refreshToken()
                        .build()
        );

        manager.setAuthorizationFailureHandler((exception, principal, attributes) -> {

            if (exception instanceof OAuth2AuthorizationException authorizationException
                    && OAuth2ErrorCodes.INVALID_GRANT.equals(
                    authorizationException.getError().getErrorCode())) {

                authorizedClientService.removeAuthorizedClient(
                        EncryptedAuthorizedClientService.GOOGLE_DRIVE_REGISTRATION_ID,
                        principal.getName()
                );
            }
        });

        return manager;
    }

}
