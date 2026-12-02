package org.esfe.easymenu.modelos;

import jakarta.persistence.*;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "pagos")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Pago {

    public static final int MAX_MOTIVO_REEMBOLSO_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pedido_id", nullable = false, unique = true)
    private Pedido pedido;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal montoTotal;

    @Column(precision = 10, scale = 2)
    private BigDecimal montoRecibido;

    @Column(precision = 10, scale = 2)
    private BigDecimal cambio;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private MetodoPago metodoPago;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EstadoPago estado = EstadoPago.COMPLETADO;

    @Column(nullable = false)
    private LocalDateTime fechaHora;

    @Column(nullable = true)
    private LocalDateTime fechaReembolso;

    @Size(max = MAX_MOTIVO_REEMBOLSO_LENGTH)
    @Column(length = MAX_MOTIVO_REEMBOLSO_LENGTH)
    private String motivoReembolso;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "detalle_faltante_id")
    private DetallePedido detalleFaltante;

    @Column(name = "motivo_solicitud_reembolso", length = MAX_MOTIVO_REEMBOLSO_LENGTH)
    private String motivoSolicitudReembolso;

    @Column(name = "solicitado_por", length = 150)
    private String solicitadoPor;

    @Column(name = "fecha_solicitud_reembolso")
    private LocalDateTime fechaSolicitudReembolso;

    @PrePersist
    public void prePersist() {
        this.fechaHora = LocalDateTime.now();
    }
}

