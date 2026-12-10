package com.aieyaan.splynt.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    // React uses inline styles for data-driven elements. Scripts must come from this origin.
    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; script-src 'self'; script-src-attr 'none'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; "
            + "object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'";

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, org.springframework.jdbc.core.JdbcTemplate db,
            @Value("${splynt.security.content-security-policy-enabled:false}") boolean contentSecurityPolicyEnabled)
            throws Exception {

        http
                .csrf(AbstractHttpConfigurer::disable)

                .sessionManagement(session -> session
                        .sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        ))

                .authorizeHttpRequests(authorize -> authorize
                        /*
                         * React application files must be publicly accessible.
                         * Authentication is handled by the React login page.
                         */
                        .requestMatchers(
                                "/",
                                "/index.html",
                                "/assets/**",
                                "/favicon.svg",
                                "/privacy.html",
                                "/eula.html",
                                "/support.html",
                                "/public-pages.css",
                                "/icons.svg",
                                "/error"
                        )
                        .permitAll()

                        /*
                         * Registration and login must remain public because
                         * users do not have a JWT before authenticating.
                         */
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/public/inquiries",
                                "/api/integrations/clover/webhook",
                                "/api/integrations/clover/webhooks",
                                "/api/auth/password-reset/request",
                                "/api/auth/password-reset/confirm",
                                "/api/auth/email-verification/request",
                                "/api/auth/email-verification/confirm",
                                "/api/auth/register",
                                "/api/auth/login"
                        )
                        .permitAll()

                        /*
                         * Clover must access this endpoint before a Splynt
                         * JWT exists.
                         */
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/recovery/status",
                                "/api/integrations/clover/connect",
                                "/api/integrations/clover/launch"
                        )
                        .permitAll()

                        /*
                         * Health checks are used by Docker and AWS.
                         * Swagger remains accessible during development.
                         */
                        .requestMatchers(
                                "/actuator/health",
                                "/actuator/health/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/v3/api-docs/**"
                        )
                        .permitAll()

                        /*
                         * Every other API request requires a valid JWT.
                         */
                        .anyRequest()
                        .authenticated())

                .formLogin(AbstractHttpConfigurer::disable)

                .httpBasic(AbstractHttpConfigurer::disable)

                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(Customizer.withDefaults()));

        if (contentSecurityPolicyEnabled) {
            http.headers(headers -> headers
                    .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                    .referrerPolicy(referrer -> referrer.policy(
                            org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)));
        }
        http.addFilterAfter(new com.aieyaan.splynt.security.SecurityAuditFilter(db), org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
