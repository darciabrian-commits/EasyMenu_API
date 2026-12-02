package org.esfe.easymenu.servicios.implementaciones;

import org.esfe.easymenu.dtos.PagoDTO;
import org.esfe.easymenu.dtos.ProcesarPagoDTO;
import org.esfe.easymenu.dtos.ResumenVentasResponseDTO;
import org.esfe.easymenu.dtos.SolicitarReembolsoRequestDTO;
import org.esfe.easymenu.dtos.SolicitudReembolsoResponseDTO;
import org.esfe.easymenu.excepcion.ConflictoReembolsoException;
import org.esfe.easymenu.excepcion.RecursoNoEncontradoException;
import org.esfe.easymenu.excepcion.ReglaNegocioException;
import org.esfe.easymenu.modelos.*;
import org.esfe.easymenu.repositorios.DetallePedidoRepository;
import org.esfe.easymenu.repositorios.PagoRepository;
import org.esfe.easymenu.repositorios.PedidoRepository;
import org.esfe.easymenu.servicios.interfaces.IPagoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class PagoServiceImpl implements IPagoService {

    @Autowired
    private PagoRepository pagoRepository;

    @Autowired
    private PedidoRepository pedidoRepository;

    @Autowired
    private DetallePedidoRepository detallePedidoRepository;

    @Override
    @Transactional // HU-5: Garantiza integridad transaccional entre Pedido y Pago
    public PagoDTO cobrarPedido(ProcesarPagoDTO dto) {
        // HU-5: Validar existencia del pedido
        Pedido pedido = pedidoRepository.buscarPorIdConBloqueo(dto.getPedidoId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Pedido no encontrado con ID: " + dto.getPedidoId()));

               // Solo se puede cobrar un pedido que está esperando el pago
        if (pedido.getEstado() != EstadoPedido.PENDIENTE_PAGO) {
            throw new ReglaNegocioException("Solo se puede cobrar un pedido pendiente de pago. Estado actual: " + pedido.getEstado());
        }

        // HU-5: Evitar cobro duplicado
        if (pagoRepository.existsByPedidoId(dto.getPedidoId())) {
            throw new ReglaNegocioException("El pedido ID: " + dto.getPedidoId() + " ya ha sido cobrado previamente");
        }

        Pago pago = new Pago();
        pago.setPedido(pedido);
        pago.setMontoTotal(pedido.getTotal());
        pago.setMetodoPago(dto.getMetodoPago());
        pago.setEstado(EstadoPago.COMPLETADO);

        // HU-9: Validación de dinero recibido y cálculo de cambio
        if (dto.getMetodoPago() == MetodoPago.EFECTIVO) {
            if (dto.getMontoRecibido() == null || dto.getMontoRecibido().compareTo(pedido.getTotal()) < 0) {
                throw new ReglaNegocioException("El monto recibido ($"
                        + (dto.getMontoRecibido() != null ? dto.getMontoRecibido() : 0)
                        + ") es menor al total a pagar ($" + pedido.getTotal() + ")");
            }
            pago.setMontoRecibido(dto.getMontoRecibido());
            pago.setCambio(dto.getMontoRecibido().subtract(pedido.getTotal()));
        } else {
            pago.setMontoRecibido(pedido.getTotal());
            pago.setCambio(BigDecimal.ZERO);
        }

               // Tras cobrar, el pedido pasa a la cocina
        pedido.setEstado(EstadoPedido.RECIBIDO);
        pedidoRepository.save(pedido);

        Pago guardado = pagoRepository.save(pago);
        return convertirADto(guardado);
    }

    @Override
    @Transactional(readOnly = true)
    public PagoDTO obtenerPorId(Long id) {
        Pago pago = pagoRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Registro de pago no encontrado con ID: " + id));
        return convertirADto(pago);
    }

    @Override
    @Transactional(readOnly = true)
    public PagoDTO obtenerPorPedidoId(Long pedidoId) {
        Pago pago = pagoRepository.findByPedidoId(pedidoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe comprobante de pago para el pedido ID: " + pedidoId));
        return convertirADto(pago);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PagoDTO> obtenerTodos() {
        return pagoRepository.findAll().stream()
                .map(this::convertirADto)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional // HU-12: Operación atómica de reembolso
    public PagoDTO reembolsarPago(Long pagoId, String motivo) {
        Long pedidoId = pagoRepository.buscarPedidoIdPorPagoId(pagoId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Registro de pago no encontrado con ID: " + pagoId));
        Pedido pedido = pedidoRepository.buscarPorIdConBloqueo(pedidoId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Registro de pago no encontrado con ID: " + pagoId));
        Pago pago = pagoRepository.buscarPorIdConBloqueo(pagoId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Registro de pago no encontrado con ID: " + pagoId));

        if (!pedidoId.equals(pago.getPedido().getId())) {
            throw new ReglaNegocioException(
                    "El pedido asociado al pago cambió durante el reembolso");
        }

        if (pago.getEstado() != EstadoPago.COMPLETADO) {
            throw new ReglaNegocioException("Solo se pueden reembolsar pagos completados");
        }

        if (motivo == null || motivo.trim().isEmpty()) {
            throw new ReglaNegocioException("Debe especificar un motivo válido para procesar el reembolso");
        }

        String motivoNormalizado = motivo.trim();
        if (motivoNormalizado.length() > Pago.MAX_MOTIVO_REEMBOLSO_LENGTH) {
            throw new ReglaNegocioException(
                    "El motivo del reembolso no puede superar 255 caracteres");
        }
        pago.setFechaReembolso(LocalDateTime.now());
        pago.setEstado(EstadoPago.REEMBOLSADO);
        pago.setMotivoReembolso(motivoNormalizado);

        pedido.setEstado(EstadoPedido.REEMBOLSADO);
        pedidoRepository.save(pedido);

        return convertirADto(pagoRepository.save(pago));
    }

    @Override
    @Transactional
    public SolicitudReembolsoResponseDTO solicitarReembolso(
            Long pedidoId, SolicitarReembolsoRequestDTO solicitud, String solicitadoPor) {
        Pedido pedido = pedidoRepository.buscarPorIdConBloqueo(pedidoId)
                .orElseThrow(() -> new RecursoNoEncontradoException(
                        "Pedido no encontrado con el ID: " + pedidoId));

        Pago pago = pagoRepository.buscarPorPedidoIdConBloqueo(pedidoId)
                .orElseThrow(() -> new ReglaNegocioException(
                        "Solo se puede solicitar reembolso para un pedido con pago completado"));

        if (pedido.getEstado() == EstadoPedido.PENDIENTE_REEMBOLSO
                || pago.getFechaSolicitudReembolso() != null) {
            throw new ConflictoReembolsoException(
                    "El pedido ya tiene una solicitud de reembolso");
        }

        boolean estadoPagadoActivo = pedido.getEstado() == EstadoPedido.RECIBIDO
                || pedido.getEstado() == EstadoPedido.EN_PREPARACION
                || pedido.getEstado() == EstadoPedido.LISTO
                || pedido.getEstado() == EstadoPedido.ENTREGADO;
        if (!estadoPagadoActivo || pago.getEstado() != EstadoPago.COMPLETADO) {
            throw new ReglaNegocioException(
                    "Solo se puede solicitar reembolso para un pedido pagado y activo");
        }

        if (solicitud == null || solicitud.detallePedidoId() == null) {
            throw new ReglaNegocioException("Debe indicar el detalle del producto faltante");
        }
        DetallePedido detalle = detallePedidoRepository
                .findByIdAndPedidoId(solicitud.detallePedidoId(), pedidoId)
                .orElseThrow(() -> new ReglaNegocioException(
                        "El detalle indicado no pertenece al pedido"));

        String motivo = solicitud.motivo() == null ? "" : solicitud.motivo().trim();
        if (motivo.isEmpty()) {
            throw new ReglaNegocioException("Debe indicar el motivo de la solicitud");
        }
        if (motivo.length() > Pago.MAX_MOTIVO_REEMBOLSO_LENGTH) {
            throw new ReglaNegocioException("El motivo no puede superar 255 caracteres");
        }
        if (solicitadoPor == null || solicitadoPor.isBlank() || solicitadoPor.length() > 150) {
            throw new ReglaNegocioException("No se pudo identificar al usuario solicitante");
        }

        LocalDateTime fechaSolicitud = LocalDateTime.now();
        pago.setDetalleFaltante(detalle);
        pago.setMotivoSolicitudReembolso(motivo);
        pago.setSolicitadoPor(solicitadoPor);
        pago.setFechaSolicitudReembolso(fechaSolicitud);
        pedido.setEstado(EstadoPedido.PENDIENTE_REEMBOLSO);
        pedidoRepository.save(pedido);
        pagoRepository.save(pago);

        return new SolicitudReembolsoResponseDTO(
                pedido.getId(),
                detalle.getId(),
                pedido.getEstado(),
                pago.getEstado(),
                motivo,
                solicitadoPor,
                fechaSolicitud);
    }

    @Override
    @Transactional(readOnly = true)
    public ResumenVentasResponseDTO obtenerResumenVentas(LocalDate fecha) {
        LocalDateTime inicio = fecha.atStartOfDay();
        LocalDateTime fin = fecha.plusDays(1).atStartOfDay();

        PagoRepository.ResumenCobrosProjection cobros =
                pagoRepository.resumirCobrosEntre(inicio, fin);
        PagoRepository.ResumenReembolsosProjection reembolsos =
                pagoRepository.resumirReembolsosEntre(inicio, fin);

        BigDecimal efectivo = importeOCero(cobros.getTotalCobradoEfectivo());
        BigDecimal tarjeta = importeOCero(cobros.getTotalCobradoTarjeta());
        BigDecimal transferencia = importeOCero(cobros.getTotalCobradoTransferencia());
        BigDecimal totalBruto = efectivo.add(tarjeta).add(transferencia);
        BigDecimal totalReembolsos = importeOCero(reembolsos.getTotalReembolsos());

        return new ResumenVentasResponseDTO(
                fecha,
                cantidadOCero(cobros.getCantidadCobros()),
                efectivo,
                tarjeta,
                transferencia,
                totalBruto,
                cantidadOCero(reembolsos.getCantidadReembolsos()),
                totalReembolsos,
                totalBruto.subtract(totalReembolsos));
    }

    private BigDecimal importeOCero(BigDecimal importe) {
        return importe == null ? BigDecimal.ZERO : importe;
    }

    private long cantidadOCero(Long cantidad) {
        return cantidad == null ? 0 : cantidad;
    }

    private PagoDTO convertirADto(Pago pago) {
        PagoDTO dto = new PagoDTO();
        dto.setId(pago.getId());
        dto.setPedidoId(pago.getPedido().getId());
        dto.setClienteOMesa(pago.getPedido().getClienteOMesa());
        dto.setMontoTotal(pago.getMontoTotal());
        dto.setMontoRecibido(pago.getMontoRecibido());
        dto.setCambio(pago.getCambio());
        dto.setMetodoPago(pago.getMetodoPago());
        dto.setEstado(pago.getEstado());
        dto.setEstadoPedido(pago.getPedido().getEstado());
        dto.setFechaHora(pago.getFechaHora());
        dto.setMotivoReembolso(pago.getMotivoReembolso());
        DetallePedido detalleFaltante = pago.getDetalleFaltante();
        if (detalleFaltante != null) {
            dto.setDetalleFaltanteId(detalleFaltante.getId());
            if (detalleFaltante.getProducto() != null) {
                dto.setProductoFaltanteId(detalleFaltante.getProducto().getId());
                dto.setProductoFaltanteNombre(detalleFaltante.getProducto().getNombre());
            }
        }
        dto.setMotivoSolicitudReembolso(pago.getMotivoSolicitudReembolso());
        dto.setSolicitadoPor(pago.getSolicitadoPor());
        dto.setFechaSolicitudReembolso(pago.getFechaSolicitudReembolso());
        return dto;
    }
}

