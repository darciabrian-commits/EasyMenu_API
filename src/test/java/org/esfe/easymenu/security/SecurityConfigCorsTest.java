package org.esfe.easymenu.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class SecurityConfigCorsTest {

    @Test
    void agregaSoloOrigenesExactosConfiguradosYConservaOrigenesDeDesarrollo() {
        CorsConfigurationSource source = securityConfig().corsConfigurationSource(
                "https://web.example.test, https://mobile.example.test");
        CorsConfiguration configuration = source.getCorsConfiguration(
                new MockHttpServletRequest("GET", "/api/productos"));

        assertEquals(
                "https://web.example.test",
                configuration.checkOrigin("https://web.example.test"));
        assertEquals(
                "https://mobile.example.test",
                configuration.checkOrigin("https://mobile.example.test"));
        assertEquals(
                "http://localhost:3000",
                configuration.checkOrigin("http://localhost:3000"));
        assertEquals(
                "https://codespace.app.github.dev",
                configuration.checkOrigin("https://codespace.app.github.dev"));
        assertNull(configuration.checkOrigin("https://unlisted.example.test"));
    }

    @Test
    void rechazaComodinesYRutasEnOrigenesConfigurados() {
        assertThrows(
                IllegalArgumentException.class,
                () -> securityConfig().corsConfigurationSource("*"));
        assertThrows(
                IllegalArgumentException.class,
                () -> securityConfig().corsConfigurationSource("https://web.example.test/path"));
    }

    private SecurityConfig securityConfig() {
        return new SecurityConfig(
                mock(JwtFilter.class),
                mock(CustomUserDetailsService.class));
    }
}
