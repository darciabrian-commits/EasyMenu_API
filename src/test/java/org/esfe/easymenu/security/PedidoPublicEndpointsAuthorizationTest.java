package org.esfe.easymenu.security;

import org.esfe.easymenu.controladores.PedidoController;
import org.esfe.easymenu.dtos.CrearPedidoRequestDTO;
import org.esfe.easymenu.dtos.PedidoResponseDTO;
import org.esfe.easymenu.dtos.SolicitudReembolsoResponseDTO;
import org.esfe.easymenu.excepcion.ConflictoIdempotenciaException;
import org.esfe.easymenu.excepcion.ConflictoReembolsoException;
import org.esfe.easymenu.excepcion.RecursoNoEncontradoException;
import org.esfe.easymenu.modelos.EstadoPago;
import org.esfe.easymenu.modelos.EstadoPedido;
import org.esfe.easymenu.modelos.RolUsuario;
import org.esfe.easymenu.modelos.Usuario;
import org.esfe.easymenu.repositorios.UsuarioRepository;
import org.esfe.easymenu.servicios.interfaces.IPagoService;
import org.esfe.easymenu.servicios.interfaces.PedidoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PedidoController.class)
@AutoConfigureMockMvc
@Import({
        SecurityConfig.class,
        JwtFilter.class,
        CustomUserDetailsService.class,
        JwtUtil.class,
        org.esfe.easymenu.excepcion.GlobalExceptionHandler.class
})
class PedidoPublicEndpointsAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtUtil jwtUtil;

    @MockBean
    private UsuarioRepository usuarioRepository;

    @MockBean
    private PedidoService pedidoService;

    @MockBean
    private IPagoService pagoService;

    @Test
    void consultaYCancelacionPorCodigoSiguenSiendoPublicas() throws Exception {
        PedidoResponseDTO pedido = new PedidoResponseDTO();
        pedido.setCodigoCorto("ABC123");
        when(pedidoService.obtenerPorCodigo("ABC123")).thenReturn(pedido);
        when(pedidoService.crearPedido(
                any(CrearPedidoRequestDTO.class), isNull())).thenReturn(pedido);

        mockMvc.perform(get("/api/pedidos/codigo/ABC123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigoCorto").value("ABC123"));

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 4","items":[{"productoId":7,"cantidad":1}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigoCorto").value("ABC123"));

        mockMvc.perform(patch("/api/pedidos/codigo/ABC123/cancelar"))
                .andExpect(status().isNoContent());

        verify(pedidoService).obtenerPorCodigo("ABC123");
        verify(pedidoService).crearPedido(any(CrearPedidoRequestDTO.class), isNull());
        verify(pedidoService).cancelarPedidoPorCodigo("ABC123");
    }

    @Test
    void postPedidoAceptaLaClaveOpcionalYTraduceConflictosA409() throws Exception {
        PedidoResponseDTO pedido = new PedidoResponseDTO();
        pedido.setCodigoCorto("ABCDEFGHJK");
        String idempotencyKey = UUID.randomUUID().toString();
        when(pedidoService.crearPedido(
                any(CrearPedidoRequestDTO.class), eq(idempotencyKey))).thenReturn(pedido);

        mockMvc.perform(post("/api/pedidos")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 4","items":[{"productoId":7,"cantidad":1}]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigoCorto").value("ABCDEFGHJK"));
        verify(pedidoService).crearPedido(any(CrearPedidoRequestDTO.class), eq(idempotencyKey));

        String conflictKey = UUID.randomUUID().toString();
        when(pedidoService.crearPedido(
                any(CrearPedidoRequestDTO.class), eq(conflictKey)))
                .thenThrow(new ConflictoIdempotenciaException("La clave ya tiene otro contenido"));

        mockMvc.perform(post("/api/pedidos")
                        .header("Idempotency-Key", conflictKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 5","items":[{"productoId":7,"cantidad":1}]}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.estado").value(409));
    }

    @Test
    void postPedidoRechazaEntradasQueExcedenLosLimitesDeDatos() throws Exception {
        String item = "{\"productoId\":7,\"cantidad\":1}";
        String pedidoConMuchosItems = "{\"clienteOMesa\":\"Mesa 4\",\"items\":["
                + String.join(",", java.util.Collections.nCopies(101, item)) + "]}";

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"%s","items":[{"productoId":7,"cantidad":1}]}
                                """.formatted("M".repeat(101))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 4","items":[{"productoId":7,"cantidad":0}]}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 4","items":[{"productoId":-7,"cantidad":1}]}
                                """))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clienteOMesa":"Mesa 4","items":[{"productoId":7,"cantidad":1,"notas":"%s"}]}
                                """.formatted("N".repeat(256))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(pedidoConMuchosItems))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clienteOMesa\":"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pedidoService);
    }

    @Test
    void erroresPublicosNoRevelanElCodigoNiLaExistenciaDelPedido() throws Exception {
        when(pedidoService.obtenerPorCodigo("ABC123"))
                .thenThrow(new RecursoNoEncontradoException("Pedido no disponible"));
        doThrow(new RecursoNoEncontradoException("Pedido no disponible"))
                .when(pedidoService).cancelarPedidoPorCodigo("ABC123");

        mockMvc.perform(get("/api/pedidos/codigo/ABC123"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value("Pedido no disponible"));
        mockMvc.perform(patch("/api/pedidos/codigo/ABC123/cancelar"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.mensaje").value("Pedido no disponible"));
    }

    @Test
    void rutasInternasDePedidosRechazanSolicitudesSinAutenticacion() throws Exception {
        mockMvc.perform(get("/api/pedidos"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/pedidos/1"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/pedidos/estado/PENDIENTE"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/pedidos/1/estado").param("estado", "RECIBIDO"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/pedidos/1/cancelar"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/pedidos/42/solicitar-reembolso")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"detallePedidoId":81,"motivo":"Producto faltante"}
                                """))
                .andExpect(status().isForbidden());

        verifyNoInteractions(pedidoService);
        verifyNoInteractions(pagoService);
    }

    @Test
    void soloCocinaYAdministradorPuedenSolicitarReembolso() throws Exception {
        SolicitudReembolsoResponseDTO respuesta = new SolicitudReembolsoResponseDTO(
                42L, 81L, EstadoPedido.PENDIENTE_REEMBOLSO, EstadoPago.COMPLETADO,
                "Producto faltante", "cocina@easymenu.com", LocalDateTime.of(2026, 12, 2, 18, 0));
        when(pagoService.solicitarReembolso(
                eq(42L), any(), anyString())).thenReturn(respuesta);

        for (RolUsuario role : java.util.List.of(
                RolUsuario.COCINA, RolUsuario.ADMINISTRADOR)) {
            String email = role.name().toLowerCase() + "@easymenu.com";
            Usuario usuario = new Usuario(role.name(), email, "hash", role);
            usuario.setActivo(true);
            when(usuarioRepository.findByCorreo(email)).thenReturn(Optional.of(usuario));
            String token = jwtUtil.generarToken(
                    User.withUsername(email).password("unused").roles(role.name()).build());

            mockMvc.perform(post("/api/pedidos/42/solicitar-reembolso")
                            .header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"detallePedidoId":81,"motivo":"Producto faltante"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estadoPedido").value("PENDIENTE_REEMBOLSO"))
                    .andExpect(jsonPath("$.estadoPago").value("COMPLETADO"))
                    .andExpect(jsonPath("$.detallePedidoId").value(81));
        }

        String cashierEmail = "cajero@easymenu.com";
        Usuario cashier = new Usuario("Cajero", cashierEmail, "hash", RolUsuario.CAJERO);
        cashier.setActivo(true);
        when(usuarioRepository.findByCorreo(cashierEmail)).thenReturn(Optional.of(cashier));
        String cashierToken = jwtUtil.generarToken(
                User.withUsername(cashierEmail).password("unused").roles("CAJERO").build());
        mockMvc.perform(post("/api/pedidos/42/solicitar-reembolso")
                        .header("Authorization", "Bearer " + cashierToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"detallePedidoId":81,"motivo":"Producto faltante"}
                                """))
                .andExpect(status().isForbidden());

        verify(pagoService).solicitarReembolso(
                eq(42L), any(), eq("cocina@easymenu.com"));
        verify(pagoService).solicitarReembolso(
                eq(42L), any(), eq("administrador@easymenu.com"));
        verifyNoMoreInteractions(pagoService);
    }

    @Test
    void solicitudDeReembolsoValidaDetalleYMotivoAntesDeInvocarElServicio() throws Exception {
        String email = "admin@easymenu.com";
        Usuario admin = new Usuario("Admin", email, "hash", RolUsuario.ADMINISTRADOR);
        admin.setActivo(true);
        when(usuarioRepository.findByCorreo(email)).thenReturn(Optional.of(admin));
        String token = jwtUtil.generarToken(
                User.withUsername(email).password("unused").roles("ADMINISTRADOR").build());

        mockMvc.perform(post("/api/pedidos/42/solicitar-reembolso")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"detallePedidoId":0,"motivo":"%s"}
                                """.formatted("x".repeat(256))))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pagoService);
    }

    @Test
    void conflictoDeSolicitudDuplicadaSeExponeComo409() throws Exception {
        String email = "cocina@easymenu.com";
        Usuario cocina = new Usuario("Cocina", email, "hash", RolUsuario.COCINA);
        cocina.setActivo(true);
        when(usuarioRepository.findByCorreo(email)).thenReturn(Optional.of(cocina));
        String token = jwtUtil.generarToken(
                User.withUsername(email).password("unused").roles("COCINA").build());
        when(pagoService.solicitarReembolso(eq(42L), any(), eq(email)))
                .thenThrow(new ConflictoReembolsoException(
                        "El pedido ya tiene una solicitud de reembolso"));

        mockMvc.perform(post("/api/pedidos/42/solicitar-reembolso")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"detallePedidoId":81,"motivo":"Producto faltante"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.estado").value(409));
    }

    @Test
    void soloPostLoginEsPublicoDentroDeLaRutaDeAutenticacion() throws Exception {
        mockMvc.perform(get("/api/auth/otra-ruta"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(pedidoService);
    }

    @Test
    void personalAutorizadoConservaAccesoAOperacionesInternasExistentes() throws Exception {
        when(pedidoService.obtenerTodos()).thenReturn(java.util.List.of());

        for (RolUsuario role : java.util.List.of(
                RolUsuario.ADMINISTRADOR,
                RolUsuario.CAJERO,
                RolUsuario.COCINA
        )) {
            String email = role.name().toLowerCase() + "@easymenu.com";
            Usuario usuario = new Usuario(role.name(), email, "hash", role);
            usuario.setActivo(true);
            when(usuarioRepository.findByCorreo(email)).thenReturn(Optional.of(usuario));
            String token = jwtUtil.generarToken(
                    User.withUsername(email).password("unused").roles(role.name()).build()
            );

            mockMvc.perform(get("/api/pedidos")
                            .header("Authorization", "Bearer " + token)
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk());
        }

        verify(pedidoService, times(3)).obtenerTodos();
    }
}
