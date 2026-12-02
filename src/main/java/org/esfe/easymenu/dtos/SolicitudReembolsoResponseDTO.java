package org.esfe.easymenu.dtos;

import org.esfe.easymenu.modelos.EstadoPago;
import org.esfe.easymenu.modelos.EstadoPedido;

import java.time.LocalDateTime;

public record SolicitudReembolsoResponseDTO(
        Long pedidoId,
        Long detallePedidoId,
        EstadoPedido estadoPedido,
        EstadoPago estadoPago,
        String motivo,
        String solicitadoPor,
        LocalDateTime fechaSolicitud
) {
}
