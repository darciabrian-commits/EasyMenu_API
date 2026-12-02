package org.esfe.easymenu.controladores;

import jakarta.validation.Valid;
import org.esfe.easymenu.dtos.PagoDTO;
import org.esfe.easymenu.dtos.ProcesarPagoDTO;
import org.esfe.easymenu.dtos.ResumenVentasResponseDTO;
import org.esfe.easymenu.excepcion.ReglaNegocioException;
import org.esfe.easymenu.modelos.Pago;
import org.esfe.easymenu.servicios.interfaces.IPagoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/pagos")
public class PagoController {

    @Autowired
    private IPagoService pagoService;

    @PostMapping("/cobrar")
    public ResponseEntity<PagoDTO> cobrarPedido(@Valid @RequestBody ProcesarPagoDTO procesarPagoDTO) {
        return new ResponseEntity<>(pagoService.cobrarPedido(procesarPagoDTO), HttpStatus.CREATED);
    }

    @GetMapping
    public ResponseEntity<List<PagoDTO>> listarTodos() {
        return ResponseEntity.ok(pagoService.obtenerTodos());
    }

    @GetMapping("/resumen")
    public ResponseEntity<ResumenVentasResponseDTO> obtenerResumen(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        return ResponseEntity.ok(pagoService.obtenerResumenVentas(fecha));
    }

    @GetMapping("/{id}")
    public ResponseEntity<PagoDTO> obtenerPorId(@PathVariable Long id) {
        return ResponseEntity.ok(pagoService.obtenerPorId(id));
    }

    @GetMapping("/pedido/{pedidoId}")
    public ResponseEntity<PagoDTO> obtenerPorPedidoId(@PathVariable Long pedidoId) {
        return ResponseEntity.ok(pagoService.obtenerPorPedidoId(pedidoId));
    }

    @PatchMapping("/{id}/reembolsar")
    public ResponseEntity<PagoDTO> reembolsar(@PathVariable Long id, @RequestParam String motivo) {
        if (motivo == null || motivo.trim().isEmpty()) {
            throw new ReglaNegocioException(
                    "Debe especificar un motivo válido para procesar el reembolso");
        }
        if (motivo.trim().length() > Pago.MAX_MOTIVO_REEMBOLSO_LENGTH) {
            throw new ReglaNegocioException(
                    "El motivo del reembolso no puede superar 255 caracteres");
        }
        return ResponseEntity.ok(pagoService.reembolsarPago(id, motivo));
    }
}


