package com.aieyaan.splynt.security;

import com.aieyaan.splynt.clover.CloverTokenCipher;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("prod")
class ProductionConfiguration {
    private static final String CLOVER = "splynt.integrations.clover.";

    @Bean
    static BeanFactoryPostProcessor productionSettings(Environment environment) {
        return factory -> validate(environment);
    }

    static void validate(Environment environment) {
        List<String> issues = new ArrayList<>();
        if (!publicHttpsUrl(environment.getProperty("splynt.security.jwt.issuer", ""))) {
            issues.add("SPLYNT_JWT_ISSUER must be a real HTTPS URL");
        }
        if (!environment.getProperty("spring.datasource.url", "").startsWith("jdbc:postgresql://")) {
            issues.add("SPRING_DATASOURCE_URL must be a PostgreSQL JDBC URL");
        }

        boolean verification = environment.getProperty(CLOVER + "webhook-verification-enabled", Boolean.class, false);
        boolean webhookAuth = configured(environment, CLOVER + "webhook-auth-code");
        if (verification && webhookAuth) {
            issues.add("Disable CLOVER_WEBHOOK_VERIFICATION_ENABLED when CLOVER_WEBHOOK_AUTH_CODE is set");
        }

        boolean cloverConfigured = verification || webhookAuth
                || configured(environment, CLOVER + "client-id")
                || configured(environment, CLOVER + "client-secret")
                || configured(environment, CLOVER + "redirect-uri");
        if (cloverConfigured) {
            if (!configured(environment, CLOVER + "client-id")) issues.add("Set CLOVER_CLIENT_ID");
            if (!configured(environment, CLOVER + "client-secret")) issues.add("Set CLOVER_CLIENT_SECRET");
            if (!publicHttpsUrl(environment.getProperty(CLOVER + "redirect-uri", ""))) {
                issues.add("CLOVER_REDIRECT_URI must be a real HTTPS URL");
            }
            try {
                new CloverTokenCipher(environment.getProperty(CLOVER + "encryption-key", "")).validateConfiguration();
            } catch (IllegalStateException ex) {
                issues.add("CLOVER_ENCRYPTION_KEY must contain 32 Base64-encoded bytes");
            }
        }

        if (!issues.isEmpty()) {
            throw new IllegalStateException("Invalid production settings: " + String.join(". ", issues));
        }
    }

    private static boolean configured(Environment environment, String property) {
        return !environment.getProperty(property, "").isBlank();
    }

    private static boolean publicHttpsUrl(String value) {
        try {
            URI url = URI.create(value);
            String host = url.getHost();
            return "https".equalsIgnoreCase(url.getScheme()) && host != null
                    && host.contains(".") && !host.toLowerCase(java.util.Locale.ROOT).endsWith(".example")
                    && url.getUserInfo() == null && url.getFragment() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
