package org.esfe.easymenu.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record SolicitarReembolsoRequestDTO(
        @NotNull(message = "Debe indicar el detalle del producto faltante")
        @Positive(message = "El ID del detalle debe ser positivo")
        Long detallePedidoId,
        @NotBlank(message = "Debe indicar el motivo de la solicitud")
        @Size(max = 255, message = "El motivo no puede superar 255 caracteres")
        String motivo
) {
}
