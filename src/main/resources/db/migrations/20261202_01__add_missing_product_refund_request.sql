/*
 * Additive SQL Server migration for HU-13 missing-product refund requests.
 * Existing payments are preserved; the new metadata is nullable for historic rows.
 */
IF OBJECT_ID(N'dbo.pagos', N'U') IS NULL
   OR OBJECT_ID(N'dbo.detalles_pedido', N'U') IS NULL
BEGIN
    THROW 51000, 'HU-13 requiere las tablas dbo.pagos y dbo.detalles_pedido.', 1;
END;
GO

IF COL_LENGTH(N'dbo.pagos', N'detalle_faltante_id') IS NULL
BEGIN
    ALTER TABLE dbo.pagos
        ADD detalle_faltante_id bigint NULL;
END;
GO

IF COL_LENGTH(N'dbo.pagos', N'motivo_solicitud_reembolso') IS NULL
BEGIN
    ALTER TABLE dbo.pagos
        ADD motivo_solicitud_reembolso nvarchar(255) NULL;
END;
GO

IF COL_LENGTH(N'dbo.pagos', N'solicitado_por') IS NULL
BEGIN
    ALTER TABLE dbo.pagos
        ADD solicitado_por nvarchar(150) NULL;
END;
GO

IF COL_LENGTH(N'dbo.pagos', N'fecha_solicitud_reembolso') IS NULL
BEGIN
    ALTER TABLE dbo.pagos
        ADD fecha_solicitud_reembolso datetime2(6) NULL;
END;
GO

IF NOT EXISTS (
    SELECT 1
    FROM sys.foreign_keys
    WHERE name = N'FK_pagos_detalles_pedido_detalle_faltante'
      AND parent_object_id = OBJECT_ID(N'dbo.pagos')
)
BEGIN
    ALTER TABLE dbo.pagos
        ADD CONSTRAINT FK_pagos_detalles_pedido_detalle_faltante
        FOREIGN KEY (detalle_faltante_id)
        REFERENCES dbo.detalles_pedido(id);
END;
GO
