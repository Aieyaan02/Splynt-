package com.aieyaan.splynt.security;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigurationTest {
    @Test
    void rejectsMisconfigurationDuringStartupWithoutEchoingValues() {
        var environment = new MockEnvironment()
                .withProperty("splynt.security.jwt.issuer", "https://splynt.example")
                .withProperty("splynt.integrations.clover.client-id", "configured")
                .withProperty("splynt.integrations.clover.encryption-key", "invalid-private-value");
        environment.setActiveProfiles("prod");

        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.register(ProductionConfiguration.class);
            assertThatThrownBy(context::refresh)
                    .hasMessageContaining("SPLYNT_JWT_ISSUER")
                    .hasMessageContaining("SPRING_DATASOURCE_URL")
                    .hasMessageContaining("CLOVER_CLIENT_SECRET")
                    .hasMessageContaining("CLOVER_ENCRYPTION_KEY")
                    .hasMessageNotContaining("invalid-private-value");
        }
    }

    @Test
    void permitsInventoryOnlyProductionSettings() {
        var environment = new MockEnvironment()
                .withProperty("splynt.security.jwt.issuer", "https://splynt.onrender.com")
                .withProperty("spring.datasource.url", "jdbc:postgresql://database:5432/splynt");
        assertThatCode(() -> ProductionConfiguration.validate(environment)).doesNotThrowAnyException();
    }
}
