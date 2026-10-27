package com.xianguoji.server.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.endpoint.EndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.endpoint.web.WebEndpointAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.endpoint.web.servlet.WebMvcEndpointManagementContextConfiguration;
import org.springframework.boot.actuate.autoconfigure.health.HealthEndpointAutoConfiguration;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthEndpointTest {
    @TestConfiguration(proxyBeanMethods = false)
    static class Dependencies {
        @Bean org.springframework.web.servlet.DispatcherServlet dispatcherServlet() {
            return new org.springframework.web.servlet.DispatcherServlet();
        }
        @Bean AtomicBoolean available() { return new AtomicBoolean(true); }
        @Bean HealthIndicator dependencyHealth(AtomicBoolean available) {
            return () -> available.get() ? Health.up().build() : Health.down().withDetail("internal", "hidden").build();
        }
    }

    @Test void healthProbeReturns200Or503WithoutExposingDetails() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(EndpointAutoConfiguration.class,
                        HealthEndpointAutoConfiguration.class, WebEndpointAutoConfiguration.class,
                        JacksonAutoConfiguration.class, WebMvcAutoConfiguration.class,
                        WebMvcEndpointManagementContextConfiguration.class))
                .withUserConfiguration(Dependencies.class)
                .withPropertyValues("management.endpoints.web.exposure.include=health",
                        "management.endpoint.health.show-details=never")
                .run(context -> {
                    var mvc = MockMvcBuilders.webAppContextSetup(context.getSourceApplicationContext()).build();
                    mvc.perform(get("/actuator/health"))
                            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
                            .andExpect(jsonPath("$.components").doesNotExist());
                    context.getBean(AtomicBoolean.class).set(false);
                    mvc.perform(get("/actuator/health"))
                            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.status").value("DOWN"))
                            .andExpect(jsonPath("$.components").doesNotExist());
                    mvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
                });
    }
}
