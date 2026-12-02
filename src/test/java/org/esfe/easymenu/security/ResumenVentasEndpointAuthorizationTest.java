package org.esfe.easymenu.security;

import org.esfe.easymenu.controladores.PagoController;
import org.esfe.easymenu.dtos.PagoDTO;
import org.esfe.easymenu.dtos.ResumenVentasResponseDTO;
import org.esfe.easymenu.modelos.EstadoPago;
import org.esfe.easymenu.modelos.EstadoPedido;
import org.esfe.easymenu.modelos.RolUsuario;
import org.esfe.easymenu.modelos.Usuario;
import org.esfe.easymenu.repositorios.UsuarioRepository;
import org.esfe.easymenu.servicios.interfaces.IPagoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PagoController.class)
@AutoConfigureMockMvc
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        CustomUserDetailsService.class,
        JwtUtil.class,
        org.esfe.easymenu.excepcion.GlobalExceptionHandler.class
})
class ResumenVentasEndpointAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    @MockBean
    private UsuarioRepository usuarioRepository;

    @MockBean
    private IPagoService pagoService;

    @Test
    void soloAdministradorPuedeConsultarElResumen() throws Exception {
        LocalDate fecha = LocalDate.of(2026, 11, 16);
        when(pagoService.obtenerResumenVentas(fecha)).thenReturn(new ResumenVentasResponseDTO(
                fecha, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, 0, BigDecimal.ZERO, BigDecimal.ZERO));

        mockMvc.perform(get("/api/pagos/resumen")
                        .param("fecha", "2026-11-16")
                        .header("Authorization", bearer(tokenFor(RolUsuario.ADMINISTRADOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fecha").value("2026-11-16"))
                .andExpect(jsonPath("$.totalNetoVentas").value(0));

        verify(pagoService).obtenerResumenVentas(fecha);
    }

    @Test
    void deniegaCajeroCocinaYUsuariosNoAutenticados() throws Exception {
        for (RolUsuario role : List.of(RolUsuario.CAJERO, RolUsuario.COCINA)) {
            mockMvc.perform(get("/api/pagos/resumen")
                            .param("fecha", "2026-11-16")
                            .header("Authorization", bearer(tokenFor(role))))
                    .andExpect(status().isForbidden());
        }

        mockMvc.perform(get("/api/pagos/resumen").param("fecha", "2026-11-16"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(pagoService);
    }

    @Test
    void lasRutasDePagosExistentesSiguenPermitidasParaAdministradorYCajero() throws Exception {
        when(pagoService.obtenerTodos()).thenReturn(List.of());

        for (RolUsuario role : List.of(RolUsuario.ADMINISTRADOR, RolUsuario.CAJERO)) {
            mockMvc.perform(get("/api/pagos")
                            .header("Authorization", bearer(tokenFor(role))))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/pagos")
                        .header("Authorization", bearer(tokenFor(RolUsuario.COCINA))))
                .andExpect(status().isForbidden());

        verify(pagoService, org.mockito.Mockito.times(2)).obtenerTodos();
    }

    @Test
    void listadoAdministrativoPermiteRecuperarUnaSolicitudPendiente() throws Exception {
        PagoDTO solicitud = new PagoDTO();
        solicitud.setId(15L);
        solicitud.setPedidoId(42L);
        solicitud.setEstado(EstadoPago.COMPLETADO);
        solicitud.setEstadoPedido(EstadoPedido.PENDIENTE_REEMBOLSO);
        solicitud.setDetalleFaltanteId(81L);
        solicitud.setProductoFaltanteId(7L);
        solicitud.setProductoFaltanteNombre("Producto faltante");
        solicitud.setMotivoSolicitudReembolso("Agotado en cocina");
        solicitud.setSolicitadoPor("cocina@easymenu.com");
        solicitud.setFechaSolicitudReembolso(LocalDateTime.of(2026, 12, 2, 18, 0));
        when(pagoService.obtenerTodos()).thenReturn(List.of(solicitud));

        mockMvc.perform(get("/api/pagos")
                        .header("Authorization", bearer(tokenFor(RolUsuario.CAJERO))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].pedidoId").value(42))
                .andExpect(jsonPath("$[0].id").value(15))
                .andExpect(jsonPath("$[0].estadoPedido").value("PENDIENTE_REEMBOLSO"))
                .andExpect(jsonPath("$[0].estado").value("COMPLETADO"))
                .andExpect(jsonPath("$[0].detalleFaltanteId").value(81))
                .andExpect(jsonPath("$[0].productoFaltanteId").value(7))
                .andExpect(jsonPath("$[0].productoFaltanteNombre").value("Producto faltante"))
                .andExpect(jsonPath("$[0].motivoSolicitudReembolso").value("Agotado en cocina"))
                .andExpect(jsonPath("$[0].solicitadoPor").value("cocina@easymenu.com"))
                .andExpect(jsonPath("$[0].fechaSolicitudReembolso")
                        .value("2026-12-02T18:00:00"));
    }

    @Test
    void consultaDePagoPorPedidoPermiteAdministradorYCajeroPeroNoCocinaNiAnonimos()
            throws Exception {
        PagoDTO pago = new PagoDTO();
        pago.setId(9L);
        pago.setPedidoId(42L);
        pago.setEstado(EstadoPago.REEMBOLSADO);
        pago.setMotivoReembolso("Pedido cancelado");
        when(pagoService.obtenerPorPedidoId(42L)).thenReturn(pago);

        for (RolUsuario role : List.of(RolUsuario.ADMINISTRADOR, RolUsuario.CAJERO)) {
            mockMvc.perform(get("/api/pagos/pedido/42")
                            .header("Authorization", bearer(tokenFor(role))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(9))
                    .andExpect(jsonPath("$.pedidoId").value(42))
                    .andExpect(jsonPath("$.estado").value("REEMBOLSADO"))
                    .andExpect(jsonPath("$.motivoReembolso").value("Pedido cancelado"));
        }

        mockMvc.perform(get("/api/pagos/pedido/42")
                        .header("Authorization", bearer(tokenFor(RolUsuario.COCINA))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/pagos/pedido/42"))
                .andExpect(status().isForbidden());

        verify(pagoService, org.mockito.Mockito.times(2)).obtenerPorPedidoId(42L);
    }

    @Test
    void cocinaNoPuedeCobrarNiInvocarElServicioDePagos() throws Exception {
        mockMvc.perform(post("/api/pagos/cobrar")
                        .header("Authorization", bearer(tokenFor(RolUsuario.COCINA)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(pagoService);
    }

    @Test
    void fechaDebeTenerFormatoIso() throws Exception {
        mockMvc.perform(get("/api/pagos/resumen")
                        .param("fecha", "16-11-2026")
                        .header("Authorization", bearer(tokenFor(RolUsuario.ADMINISTRADOR))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pagoService);
    }

    @Test
    void motivoDeReembolsoMayorA255CaracteresDevuelve400() throws Exception {
        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .param("motivo", "x".repeat(256))
                        .header("Authorization", bearer(tokenFor(RolUsuario.ADMINISTRADOR))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pagoService);
    }

    @Test
    void motivoDeReembolsoFaltanteOVacioDevuelve400() throws Exception {
        String adminToken = bearer(tokenFor(RolUsuario.ADMINISTRADOR));

        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .header("Authorization", adminToken))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .header("Authorization", adminToken)
                        .param("motivo", "   "))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pagoService);
    }

    @Test
    void motivoDeReembolsoDe255CaracteresConservaElContrato() throws Exception {
        String motivo = "x".repeat(255);
        PagoDTO pago = new PagoDTO();
        pago.setId(9L);
        pago.setEstado(EstadoPago.REEMBOLSADO);
        pago.setMotivoReembolso(motivo);
        when(pagoService.reembolsarPago(9L, motivo)).thenReturn(pago);

        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .param("motivo", motivo)
                        .header("Authorization", bearer(tokenFor(RolUsuario.ADMINISTRADOR))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivoReembolso").value(motivo));

        verify(pagoService).reembolsarPago(9L, motivo);
    }

    @Test
    void reembolsoManualSoloEstaDisponibleParaCajeroYAdministrador() throws Exception {
        PagoDTO pago = new PagoDTO();
        pago.setId(9L);
        pago.setEstado(EstadoPago.REEMBOLSADO);
        when(pagoService.reembolsarPago(9L, "Reembolso autorizado"))
                .thenReturn(pago);

        for (RolUsuario role : List.of(RolUsuario.ADMINISTRADOR, RolUsuario.CAJERO)) {
            mockMvc.perform(patch("/api/pagos/9/reembolsar")
                            .param("motivo", "Reembolso autorizado")
                            .header("Authorization", bearer(tokenFor(role))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("REEMBOLSADO"));
        }

        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .param("motivo", "Reembolso autorizado")
                        .header("Authorization", bearer(tokenFor(RolUsuario.COCINA))))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/pagos/9/reembolsar")
                        .param("motivo", "Reembolso autorizado"))
                .andExpect(status().isForbidden());

        verify(pagoService, org.mockito.Mockito.times(2))
                .reembolsarPago(9L, "Reembolso autorizado");
    }

    private String tokenFor(RolUsuario role) {
        String email = role.name().toLowerCase() + "@easymenu.com";
        Usuario usuario = new Usuario("Usuario", email, "hash", role);
        usuario.setActivo(true);
        when(usuarioRepository.findByCorreo(email)).thenReturn(Optional.of(usuario));
        return jwtUtil.generarToken(User.withUsername(email).password("unused").roles(role.name()).build());
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
