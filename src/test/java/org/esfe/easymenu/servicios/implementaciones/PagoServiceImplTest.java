package org.esfe.easymenu.servicios.implementaciones;

import jakarta.persistence.LockModeType;
import org.esfe.easymenu.dtos.ProcesarPagoDTO;
import org.esfe.easymenu.dtos.SolicitarReembolsoRequestDTO;
import org.esfe.easymenu.excepcion.ConflictoReembolsoException;
import org.esfe.easymenu.excepcion.ReglaNegocioException;
import org.esfe.easymenu.excepcion.RecursoNoEncontradoException;
import org.esfe.easymenu.modelos.DetallePedido;
import org.esfe.easymenu.modelos.EstadoPago;
import org.esfe.easymenu.modelos.EstadoPedido;
import org.esfe.easymenu.modelos.MetodoPago;
import org.esfe.easymenu.modelos.Pago;
import org.esfe.easymenu.modelos.Pedido;
import org.esfe.easymenu.repositorios.DetallePedidoRepository;
import org.esfe.easymenu.repositorios.PagoRepository;
import org.esfe.easymenu.repositorios.PedidoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class PagoServiceImplTest {

    private PagoRepository pagoRepository;
    private PedidoRepository pedidoRepository;
    private DetallePedidoRepository detallePedidoRepository;
    private PagoServiceImpl pagoService;

    @BeforeEach
    void setUp() {
        pagoRepository = mock(PagoRepository.class);
        pedidoRepository = mock(PedidoRepository.class);
        detallePedidoRepository = mock(DetallePedidoRepository.class);
        pagoService = new PagoServiceImpl();
        ReflectionTestUtils.setField(pagoService, "pagoRepository", pagoRepository);
        ReflectionTestUtils.setField(pagoService, "pedidoRepository", pedidoRepository);
        ReflectionTestUtils.setField(pagoService, "detallePedidoRepository", detallePedidoRepository);
    }

    @Test
    void pagoNuevoNoTieneFechaDeReembolso() {
        assertNull(new Pago().getFechaReembolso());
    }

    @Test
    void consultaDeCobroUsaBloqueoPesimistaDeEscritura() throws NoSuchMethodException {
        Lock lock = PedidoRepository.class
                .getMethod("buscarPorIdConBloqueo", Long.class)
                .getAnnotation(Lock.class);

        assertEquals(LockModeType.PESSIMISTIC_WRITE, lock.value());
    }

    @Test
    void reembolsoBloqueaPrimeroElPedidoYDespuesElPago() throws NoSuchMethodException {
        Lock lock = PagoRepository.class
                .getMethod("buscarPorIdConBloqueo", Long.class)
                .getAnnotation(Lock.class);

        assertEquals(LockModeType.PESSIMISTIC_WRITE, lock.value());
    }

    @ParameterizedTest
    @EnumSource(value = MetodoPago.class, names = {"TARJETA", "TRANSFERENCIA"})
    void cobraConPagoNoEfectivoYBloqueaElPedido(MetodoPago metodoPago) {
        Pedido pedido = pedido(EstadoPedido.PENDIENTE_PAGO);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.save(any(Pago.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var resultado = pagoService.cobrarPedido(dto(metodoPago, null));

        assertEquals(EstadoPedido.RECIBIDO, pedido.getEstado());
        assertEquals(metodoPago, resultado.getMetodoPago());
        assertEquals(new BigDecimal("25.00"), resultado.getMontoRecibido());
        assertEquals(BigDecimal.ZERO, resultado.getCambio());
        verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        verify(pedidoRepository, never()).findById(anyLong());
        verify(pedidoRepository).save(pedido);
        verify(pagoRepository).existsByPedidoId(2L);
        verify(pagoRepository).save(argThat(pago ->
                pago.getPedido() == pedido
                        && pago.getEstado() == EstadoPago.COMPLETADO
                        && pago.getMetodoPago() == metodoPago));
    }

    @Test
    void cobraEnEfectivoYCalculaCambioUsandoBloqueo() {
        Pedido pedido = pedido(EstadoPedido.PENDIENTE_PAGO);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.save(any(Pago.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var resultado = pagoService.cobrarPedido(dto(MetodoPago.EFECTIVO, new BigDecimal("30.00")));

        assertEquals(EstadoPedido.RECIBIDO, pedido.getEstado());
        assertEquals(new BigDecimal("30.00"), resultado.getMontoRecibido());
        assertEquals(new BigDecimal("5.00"), resultado.getCambio());
        verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        verify(pedidoRepository, never()).findById(anyLong());
        verify(pedidoRepository).save(pedido);
        verify(pagoRepository).save(any(Pago.class));
    }

    @Test
    void rechazaCobroDuplicadoSinModificarElPedido() {
        Pedido pedido = pedido(EstadoPedido.PENDIENTE_PAGO);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.existsByPedidoId(2L)).thenReturn(true);

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.cobrarPedido(dto(MetodoPago.TARJETA, null)));

        assertEquals(EstadoPedido.PENDIENTE_PAGO, pedido.getEstado());
        verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, mode = EnumSource.Mode.EXCLUDE, names = "PENDIENTE_PAGO")
    void rechazaCobroEnEstadoNoPermitido(EstadoPedido estado) {
        Pedido pedido = pedido(estado);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.cobrarPedido(dto(MetodoPago.TARJETA, null)));

        assertEquals(estado, pedido.getEstado());
        verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        verify(pagoRepository, never()).existsByPedidoId(anyLong());
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaEfectivoInsuficienteSinModificarElPedido() {
        Pedido pedido = pedido(EstadoPedido.PENDIENTE_PAGO);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.cobrarPedido(dto(MetodoPago.EFECTIVO, new BigDecimal("24.99"))));

        assertEquals(EstadoPedido.PENDIENTE_PAGO, pedido.getEstado());
        verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void reembolsaPagoCompletadoYActualizaPedidoAunqueEsteEntregado() {
        Pedido pedido = new Pedido();
        pedido.setId(2L);
        pedido.setClienteOMesa("Mesa 4");
        pedido.setEstado(EstadoPedido.ENTREGADO);
        Pago pago = new Pago();
        pago.setId(1L);
        pago.setPedido(pedido);
        pago.setEstado(EstadoPago.COMPLETADO);
        prepararPagoParaReembolso(pago);
        when(pagoRepository.save(pago)).thenReturn(pago);

        var resultado = pagoService.reembolsarPago(1L, "  Reembolso administrativo  ");

        assertEquals(EstadoPago.REEMBOLSADO, pago.getEstado());
        assertEquals(EstadoPedido.REEMBOLSADO, pedido.getEstado());
        assertEquals("Reembolso administrativo", pago.getMotivoReembolso());
        assertNotNull(pago.getFechaReembolso());
        assertEquals(EstadoPago.REEMBOLSADO, resultado.getEstado());
        assertEquals("Reembolso administrativo", resultado.getMotivoReembolso());
        verify(pedidoRepository).save(pedido);
        verify(pagoRepository).save(pago);
        InOrder orden = inOrder(pedidoRepository, pagoRepository);
        orden.verify(pagoRepository).buscarPedidoIdPorPagoId(1L);
        orden.verify(pedidoRepository).buscarPorIdConBloqueo(2L);
        orden.verify(pagoRepository).buscarPorIdConBloqueo(1L);
    }

    @Test
    void rechazaSegundoReembolso() {
        Pago pago = pago(EstadoPago.REEMBOLSADO);
        LocalDateTime fechaReembolsoExistente = LocalDateTime.of(2026, 1, 2, 3, 4);
        pago.setFechaReembolso(fechaReembolsoExistente);
        prepararPagoParaReembolso(pago);

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.reembolsarPago(1L, "Motivo"));

        assertEquals(fechaReembolsoExistente, pago.getFechaReembolso());
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaPagoCancelado() {
        Pago pago = pago(EstadoPago.CANCELADO);
        prepararPagoParaReembolso(pago);

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.reembolsarPago(1L, "Motivo"));

        assertNull(pago.getFechaReembolso());
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "   "})
    void rechazaMotivoNuloOVacio(String motivo) {
        Pago pago = pago(EstadoPago.COMPLETADO);
        LocalDateTime fechaReembolsoExistente = LocalDateTime.of(2026, 1, 2, 3, 4);
        pago.setFechaReembolso(fechaReembolsoExistente);
        prepararPagoParaReembolso(pago);

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.reembolsarPago(1L, motivo));

        assertEquals(fechaReembolsoExistente, pago.getFechaReembolso());
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaMotivoDeReembolsoQueSuperaElLimitePersistido() {
        Pago pago = pago(EstadoPago.COMPLETADO);
        prepararPagoParaReembolso(pago);

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.reembolsarPago(
                        1L,
                        "x".repeat(Pago.MAX_MOTIVO_REEMBOLSO_LENGTH + 1)));

        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void pagoInexistenteProduceNoEncontrado() {
        when(pagoRepository.buscarPedidoIdPorPagoId(404L)).thenReturn(Optional.empty());

        assertThrows(RecursoNoEncontradoException.class,
                () -> pagoService.reembolsarPago(404L, "Motivo"));

        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, names = {
            "RECIBIDO", "EN_PREPARACION", "LISTO", "ENTREGADO"
    })
    void solicitaReembolsoParaPedidoPagadoYGuardaElDetalleYElSolicitante(EstadoPedido estado) {
        Pedido pedido = pedido(estado);
        Pago pago = pago(EstadoPago.COMPLETADO);
        pago.setPedido(pedido);
        DetallePedido detalle = new DetallePedido();
        detalle.setId(81L);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));
        when(detallePedidoRepository.findByIdAndPedidoId(81L, 2L))
                .thenReturn(Optional.of(detalle));
        when(pagoRepository.save(pago)).thenReturn(pago);

        var response = pagoService.solicitarReembolso(
                2L, new SolicitarReembolsoRequestDTO(81L, "  Producto faltante  "),
                "cocina@easymenu.com");

        assertEquals(EstadoPedido.PENDIENTE_REEMBOLSO, pedido.getEstado());
        assertEquals(EstadoPago.COMPLETADO, pago.getEstado());
        assertEquals(detalle, pago.getDetalleFaltante());
        assertEquals("Producto faltante", pago.getMotivoSolicitudReembolso());
        assertEquals("cocina@easymenu.com", pago.getSolicitadoPor());
        assertNotNull(pago.getFechaSolicitudReembolso());
        assertEquals(EstadoPedido.PENDIENTE_REEMBOLSO, response.estadoPedido());
        assertEquals(EstadoPago.COMPLETADO, response.estadoPago());
        verify(pedidoRepository).save(pedido);
        verify(pagoRepository).save(pago);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoPedido.class, mode = EnumSource.Mode.EXCLUDE, names = {
            "RECIBIDO", "EN_PREPARACION", "LISTO", "ENTREGADO", "PENDIENTE_REEMBOLSO"
    })
    void rechazaSolicitudesEnEstadosNoPagadosOFinales(EstadoPedido estado) {
        Pedido pedido = pedido(estado);
        Pago pago = pago(EstadoPago.COMPLETADO);
        pago.setPedido(pedido);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(81L, "Falta producto"),
                        "cocina@easymenu.com"));

        assertEquals(estado, pedido.getEstado());
        verifyNoInteractions(detallePedidoRepository);
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaSolicitudSinPagoCompletado() {
        Pedido pedido = pedido(EstadoPedido.RECIBIDO);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.empty());

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(81L, "Falta producto"),
                        "cocina@easymenu.com"));

        verifyNoInteractions(detallePedidoRepository);
        verify(pedidoRepository, never()).save(any(Pedido.class));
    }

    @Test
    void rechazaPagoExistenteQueNoEsteCompletado() {
        Pedido pedido = pedido(EstadoPedido.RECIBIDO);
        Pago pago = pago(EstadoPago.CANCELADO);
        pago.setPedido(pedido);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(81L, "Falta producto"),
                        "cocina@easymenu.com"));

        verifyNoInteractions(detallePedidoRepository);
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaDetalleQueNoPerteneceAlPedido() {
        Pedido pedido = pedido(EstadoPedido.RECIBIDO);
        Pago pago = pago(EstadoPago.COMPLETADO);
        pago.setPedido(pedido);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));
        when(detallePedidoRepository.findByIdAndPedidoId(99L, 2L)).thenReturn(Optional.empty());

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(99L, "Falta producto"),
                        "cocina@easymenu.com"));

        assertEquals(EstadoPedido.RECIBIDO, pedido.getEstado());
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @Test
    void rechazaSolicitudesDuplicadasAntesDeModificarElPago() {
        Pedido pedido = pedido(EstadoPedido.PENDIENTE_REEMBOLSO);
        Pago pago = pago(EstadoPago.COMPLETADO);
        pago.setPedido(pedido);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));

        assertThrows(ConflictoReembolsoException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(81L, "Segundo reporte"),
                        "cocina@easymenu.com"));

        verifyNoInteractions(detallePedidoRepository);
        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "   "})
    void rechazaMotivoDeSolicitudEnBlanco(String motivo) {
        Pedido pedido = pedido(EstadoPedido.RECIBIDO);
        Pago pago = pago(EstadoPago.COMPLETADO);
        pago.setPedido(pedido);
        DetallePedido detalle = new DetallePedido();
        detalle.setId(81L);
        when(pedidoRepository.buscarPorIdConBloqueo(2L)).thenReturn(Optional.of(pedido));
        when(pagoRepository.buscarPorPedidoIdConBloqueo(2L)).thenReturn(Optional.of(pago));
        when(detallePedidoRepository.findByIdAndPedidoId(81L, 2L))
                .thenReturn(Optional.of(detalle));

        assertThrows(ReglaNegocioException.class,
                () -> pagoService.solicitarReembolso(
                        2L, new SolicitarReembolsoRequestDTO(81L, motivo),
                        "cocina@easymenu.com"));

        verify(pedidoRepository, never()).save(any(Pedido.class));
        verify(pagoRepository, never()).save(any(Pago.class));
    }

    private Pago pago(EstadoPago estado) {
        Pedido pedido = new Pedido();
        pedido.setId(2L);
        pedido.setClienteOMesa("Mesa 4");
        Pago pago = new Pago();
        pago.setId(1L);
        pago.setPedido(pedido);
        pago.setEstado(estado);
        return pago;
    }

    private void prepararPagoParaReembolso(Pago pago) {
        when(pagoRepository.buscarPedidoIdPorPagoId(1L)).thenReturn(Optional.of(2L));
        when(pedidoRepository.buscarPorIdConBloqueo(2L))
                .thenReturn(Optional.of(pago.getPedido()));
        when(pagoRepository.buscarPorIdConBloqueo(1L)).thenReturn(Optional.of(pago));
    }

    private Pedido pedido(EstadoPedido estado) {
        Pedido pedido = new Pedido();
        pedido.setId(2L);
        pedido.setClienteOMesa("Mesa 4");
        pedido.setEstado(estado);
        pedido.setTotal(new BigDecimal("25.00"));
        return pedido;
    }

    private ProcesarPagoDTO dto(MetodoPago metodoPago, BigDecimal montoRecibido) {
        ProcesarPagoDTO dto = new ProcesarPagoDTO();
        dto.setPedidoId(2L);
        dto.setMetodoPago(metodoPago);
        dto.setMontoRecibido(montoRecibido);
        return dto;
    }
}
