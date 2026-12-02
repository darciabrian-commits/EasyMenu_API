package org.esfe.easymenu.servicios.interfaces;

import org.esfe.easymenu.dtos.PagoDTO;
import org.esfe.easymenu.dtos.ProcesarPagoDTO;
import org.esfe.easymenu.dtos.ResumenVentasResponseDTO;
import org.esfe.easymenu.dtos.SolicitarReembolsoRequestDTO;
import org.esfe.easymenu.dtos.SolicitudReembolsoResponseDTO;

import java.time.LocalDate;
import java.util.List;

public interface IPagoService {
    PagoDTO cobrarPedido(ProcesarPagoDTO procesarPagoDTO);
    PagoDTO obtenerPorId(Long id);
    PagoDTO obtenerPorPedidoId(Long pedidoId);
    List<PagoDTO> obtenerTodos();
    PagoDTO reembolsarPago(Long pagoId, String motivo);
    SolicitudReembolsoResponseDTO solicitarReembolso(
            Long pedidoId, SolicitarReembolsoRequestDTO solicitud, String solicitadoPor);
    ResumenVentasResponseDTO obtenerResumenVentas(LocalDate fecha);
}

