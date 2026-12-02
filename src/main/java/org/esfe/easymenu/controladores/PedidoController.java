package org.esfe.easymenu.controladores;

import jakarta.validation.Valid;
import org.esfe.easymenu.dtos.CrearPedidoRequestDTO;
import org.esfe.easymenu.dtos.PedidoResponseDTO;
import org.esfe.easymenu.dtos.SolicitarReembolsoRequestDTO;
import org.esfe.easymenu.dtos.SolicitudReembolsoResponseDTO;
import org.esfe.easymenu.modelos.EstadoPedido;
import org.esfe.easymenu.servicios.interfaces.IPagoService;
import org.esfe.easymenu.servicios.interfaces.PedidoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.security.Principal;

@RestController
@RequestMapping("/api/pedidos")
public class PedidoController {

    @Autowired
    private PedidoService pedidoService;

    @Autowired
    private IPagoService pagoService;

    @PostMapping
    public ResponseEntity<PedidoResponseDTO> crear(
            @Valid @RequestBody CrearPedidoRequestDTO pedidoDTO,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {

        return new ResponseEntity<>(
                pedidoService.crearPedido(pedidoDTO, idempotencyKey),
                HttpStatus.CREATED
        );
    }

    @GetMapping
    public ResponseEntity<List<PedidoResponseDTO>> listarTodos() {
        return ResponseEntity.ok(
                pedidoService.obtenerTodos()
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<PedidoResponseDTO> obtenerPorId(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                pedidoService.obtenerPorId(id)
        );
    }

    @GetMapping("/estado/{estado}")
    public ResponseEntity<List<PedidoResponseDTO>> obtenerPorEstado(
            @PathVariable EstadoPedido estado) {

        return ResponseEntity.ok(
                pedidoService.obtenerPorEstado(estado)
        );
    }

    @GetMapping("/codigo/{codigoCorto}")
    public ResponseEntity<PedidoResponseDTO> obtenerPorCodigo(
            @PathVariable String codigoCorto) {

        return ResponseEntity.ok(
                pedidoService.obtenerPorCodigo(codigoCorto)
        );
    }

    @PatchMapping("/{id}/estado")
    public ResponseEntity<PedidoResponseDTO> cambiarEstado(
            @PathVariable Long id,
            @RequestParam EstadoPedido estado) {

        return ResponseEntity.ok(
                pedidoService.cambiarEstado(id, estado)
        );
    }

    @PatchMapping("/{id}/cancelar")
    public ResponseEntity<Void> cancelar(
            @PathVariable Long id) {

        pedidoService.cancelarPedido(id);

        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/codigo/{codigoCorto}/cancelar")
    public ResponseEntity<Void> cancelarPorCodigo(
            @PathVariable String codigoCorto) {

        pedidoService.cancelarPedidoPorCodigo(codigoCorto);

        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/solicitar-reembolso")
    public ResponseEntity<SolicitudReembolsoResponseDTO> solicitarReembolso(
            @PathVariable Long id,
            @Valid @RequestBody SolicitarReembolsoRequestDTO solicitud,
            Principal principal) {
        return ResponseEntity.ok(
                pagoService.solicitarReembolso(id, solicitud, principal.getName()));
    }

}