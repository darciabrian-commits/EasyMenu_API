package org.esfe.easymenu.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicPedidoRateLimitFilterTest {

    @Test
    void limitaLasConsultasPublicasPorDireccionDeCliente() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules());

        for (int i = 0; i < PublicPedidoRateLimitFilter.MAX_REQUESTS_PER_WINDOW; i++) {
            MockHttpServletResponse response = perform(filter, "192.0.2.10");
            assertEquals(200, response.getStatus());
        }

        MockHttpServletResponse limitada = perform(filter, "192.0.2.10");
        assertEquals(429, limitada.getStatus());
        assertEquals(
                "Demasiadas solicitudes. Intente más tarde.",
                new ObjectMapper().readTree(limitada.getContentAsString()).get("mensaje").asText()
        );

        assertEquals(200, perform(filter, "192.0.2.11").getStatus());
    }

    @Test
    void noLimitaRutasQueNoSonConsultaNiCancelacionPublica() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules());

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/pedidos");
        request.setServletPath("/api/pedidos");
        request.setRemoteAddr("192.0.2.12");

        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain chain = (servletRequest, servletResponse) ->
                ((MockHttpServletResponse) servletResponse).setStatus(200);

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
    }

    @Test
    void limitaTambienLasCancelacionesPublicas() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules());

        for (int i = 0; i < PublicPedidoRateLimitFilter.MAX_REQUESTS_PER_WINDOW; i++) {
            assertEquals(200, perform(
                    filter,
                    "192.0.2.13",
                    "PATCH",
                    "/api/pedidos/codigo/ABC123/cancelar"
            ).getStatus());
        }

        MockHttpServletResponse limitada = perform(
                filter,
                "192.0.2.13",
                "PATCH",
                "/api/pedidos/codigo/ABC123/cancelar"
        );

        assertEquals(429, limitada.getStatus());
        assertEquals("60", limitada.getHeader("Retry-After"));
    }

    @Test
    void limitaLaCreacionPublicaConRetryAfter() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules());

        for (int i = 0; i < PublicPedidoRateLimitFilter.MAX_CREATE_REQUESTS_PER_WINDOW; i++) {
            assertEquals(200, perform(
                    filter,
                    "192.0.2.14",
                    "POST",
                    "/api/pedidos"
            ).getStatus());
        }

        MockHttpServletResponse limitada = perform(
                filter,
                "192.0.2.14",
                "POST",
                "/api/pedidos"
        );

        assertEquals(429, limitada.getStatus());
        assertEquals("60", limitada.getHeader("Retry-After"));
    }

    @Test
    void limitaIntentosDeLoginPorClienteYDevuelveRetryAfter() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                60_000,
                30,
                60,
                60_000,
                List.of("10.0.0.0/8"));

        assertEquals(200, perform(
                filter,
                "192.0.2.40",
                "POST",
                "/api/auth/login",
                "192.0.2.41"
        ).getStatus());

        MockHttpServletResponse limited = perform(
                filter,
                "192.0.2.40",
                "POST",
                "/api/auth/login",
                "192.0.2.42"
        );

        assertEquals(429, limited.getStatus());
        assertEquals("60", limited.getHeader("Retry-After"));
        assertEquals(200, perform(
                filter,
                "192.0.2.43",
                "POST",
                "/api/auth/login"
        ).getStatus());
    }

    @Test
    void identificaElClienteDeLoginTrasUnProxyConfiable() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                60_000,
                30,
                60,
                60_000,
                List.of("10.0.0.0/8"));

        assertEquals(200, perform(
                filter,
                "10.1.2.3",
                "POST",
                "/api/auth/login",
                "192.0.2.50"
        ).getStatus());
        assertEquals(429, perform(
                filter,
                "10.1.2.4",
                "POST",
                "/api/auth/login",
                "192.0.2.50"
        ).getStatus());
    }

    @Test
    void aplicaElLimiteDeLoginDeFormaAtomicaBajoConcurrencia() throws Exception {
        int maxAttempts = 5;
        int concurrentRequests = 24;
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                maxAttempts,
                60_000,
                30,
                60,
                60_000,
                List.of());
        ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
        CountDownLatch ready = new CountDownLatch(concurrentRequests);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        try {
            for (int i = 0; i < concurrentRequests; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return perform(
                            filter,
                            "192.0.2.60",
                            "POST",
                            "/api/auth/login").getStatus();
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int allowed = 0;
            int limited = 0;
            for (Future<Integer> result : results) {
                int status = result.get(5, TimeUnit.SECONDS);
                if (status == 200) {
                    allowed++;
                } else if (status == 429) {
                    limited++;
                }
            }

            assertEquals(maxAttempts, allowed);
            assertEquals(concurrentRequests - maxAttempts, limited);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void mantieneAcotadoElNumeroDeClientesInclusoConDireccionesDiferentes() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                600_000,
                30,
                60,
                600_000,
                List.of());

        for (int i = 0; i < PublicPedidoRateLimitFilter.MAX_RATE_LIMIT_BUCKETS; i++) {
            String clientAddress = "198.18." + (i / 256) + "." + (i % 256);
            assertEquals(200, perform(
                    filter,
                    clientAddress,
                    "POST",
                    "/api/auth/login").getStatus());
        }

        assertEquals(429, perform(
                filter,
                "198.19.0.1",
                "POST",
                "/api/auth/login").getStatus());
    }

    @Test
    void restableceIntentosCuandoLaVentanaDeLoginExpira() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                30,
                30,
                60,
                30,
                List.of());

        assertEquals(200, perform(filter, "192.0.2.61", "POST", "/api/auth/login").getStatus());
        assertEquals(429, perform(filter, "192.0.2.61", "POST", "/api/auth/login").getStatus());

        Thread.sleep(75);

        assertEquals(200, perform(filter, "192.0.2.61", "POST", "/api/auth/login").getStatus());
    }

    @Test
    void ignoraXForwardedForDeUnClienteSinProxyConfiable() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                60,
                60_000,
                List.of("10.0.0.0/8"));

        // Primera solicitud desde esta IP: permitida.
        assertEquals(200, perform(
                filter,
                "192.0.2.20",
                "POST",
                "/api/pedidos"
        ).getStatus());

        // La cabecera falsificada no debe permitir evadir el limite.
        // Se utiliza la IP real de la conexion: 192.0.2.20.
        assertEquals(429, perform(
                filter,
                "192.0.2.20",
                "POST",
                "/api/pedidos",
                "192.0.2.22"
        ).getStatus());

        // Otra IP real tiene su propio limite.
        // La cabecera falsificada no debe cambiar su identidad.
        assertEquals(200, perform(
                filter,
                "192.0.2.21",
                "POST",
                "/api/pedidos",
                "192.0.2.20"
        ).getStatus());

        // La segunda IP ya utilizo su solicitud permitida.
        assertEquals(429, perform(
                filter,
                "192.0.2.21",
                "POST",
                "/api/pedidos"
        ).getStatus());
    }

    @Test
    void usaLaIPClienteDelProxySoloSiElProxyEstaEnElRangoConfiable() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                60,
                60_000,
                List.of("10.0.0.0/8"));

        assertEquals(200, perform(
                filter,
                "10.1.2.3",
                "POST",
                "/api/pedidos",
                "192.0.2.30, 10.2.2.2"
        ).getStatus());

        assertEquals(429, perform(
                filter,
                "10.1.2.4",
                "POST",
                "/api/pedidos",
                "192.0.2.30"
        ).getStatus());

        assertEquals(200, perform(
                filter,
                "10.1.2.3",
                "POST",
                "/api/pedidos",
                "192.0.2.31"
        ).getStatus());
    }

    @Test
    void rechazaUnaCadenaDeProxyConfiableQueNoPermiteIdentificarAlCliente() throws Exception {
        PublicPedidoRateLimitFilter filter = new PublicPedidoRateLimitFilter(
                new ObjectMapper().findAndRegisterModules(),
                1,
                60,
                60_000,
                List.of("10.0.0.0/8"));

        MockHttpServletResponse response = perform(
                filter,
                "10.1.2.3",
                "POST",
                "/api/pedidos",
                "no-es-una-ip"
        );

        assertEquals(400, response.getStatus());
    }

    private MockHttpServletResponse perform(
            PublicPedidoRateLimitFilter filter,
            String clientAddress
    ) throws Exception {
        return perform(
                filter,
                clientAddress,
                "GET",
                "/api/pedidos/codigo/ABC123"
        );
    }

    private MockHttpServletResponse perform(
            PublicPedidoRateLimitFilter filter,
            String clientAddress,
            String method,
            String path
    ) throws Exception {
        return perform(filter, clientAddress, method, path, null);
    }

    private MockHttpServletResponse perform(
            PublicPedidoRateLimitFilter filter,
            String clientAddress,
            String method,
            String path,
            String forwardedFor
    ) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);

        request.setServletPath(path);
        request.setRemoteAddr(clientAddress);

        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }

        MockHttpServletResponse response = new MockHttpServletResponse();

        FilterChain chain = (servletRequest, servletResponse) ->
                ((MockHttpServletResponse) servletResponse).setStatus(200);

        filter.doFilter(request, response, chain);

        return response;
    }
}