package com.bankofmars.auth.security;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bankofmars.auth.token.JwtTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

class SecurityConfigTest {

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestSecurityApp {

        @Bean
        JwtTokenService jwtTokenService() {
            return mock(JwtTokenService.class);
        }

        @Bean
        JwtAuthFilter jwtAuthFilter(JwtTokenService jwtTokenService) {
            return new JwtAuthFilter(jwtTokenService);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        @Bean
        DummyEndpoints dummyEndpoints() {
            return new DummyEndpoints();
        }
    }

    @RestController
    static class DummyEndpoints {

        @GetMapping("/actuator/prometheus")
        String prometheus() {
            return "# TYPE up gauge\nup 1\n";
        }

        @GetMapping("/actuator/info")
        String info() {
            return "{}";
        }

        @GetMapping("/api/v1/status")
        String status() {
            return "{\"ok\":true}";
        }
    }

    private static MockMvc buildMvc(String exposePrometheusProperty) {
        AnnotationConfigWebApplicationContext ctx = new AnnotationConfigWebApplicationContext();
        ctx.setServletContext(new MockServletContext());
        if (exposePrometheusProperty != null) {
            MockEnvironment env = new MockEnvironment()
                    .withProperty("bom.security.expose-prometheus-publicly", exposePrometheusProperty);
            ctx.setEnvironment(env);
        }
        ctx.register(TestSecurityApp.class);
        ctx.refresh();
        return MockMvcBuilders.webAppContextSetup(ctx)
                .apply(springSecurity())
                .build();
    }

    @Test
    void prometheusRequiresOpsAdminOrAuditorByDefault() throws Exception {
        MockMvc mvc = buildMvc(null);

        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").with(user("cust").roles("CUSTOMER")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").with(user("ops").roles("OPS")))
                .andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        mvc.perform(get("/actuator/prometheus").with(user("aud").roles("AUDITOR")))
                .andExpect(status().isOk());

        mvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/status")).andExpect(status().isOk());
    }

    @Test
    void prometheusIsPublicOnlyWhenExplicitlyEnabled() throws Exception {
        MockMvc mvcDisabled = buildMvc("false");
        mvcDisabled.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());

        MockMvc mvcEnabled = buildMvc("true");
        mvcEnabled.perform(get("/actuator/prometheus")).andExpect(status().isOk());
    }
}
