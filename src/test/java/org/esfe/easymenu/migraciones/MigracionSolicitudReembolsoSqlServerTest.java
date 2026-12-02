package org.esfe.easymenu.migraciones;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MSSQLServerContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

@Testcontainers
class MigracionSolicitudReembolsoSqlServerTest {

    @Container
    private static final MSSQLServerContainer<?> SQL_SERVER =
            new MSSQLServerContainer<>("mcr.microsoft.com/mssql/server:2022-latest")
                    .acceptLicense();

    @Test
    void migraEsquemaAnteriorConservandoPedidosPagosYDetallesHistoricos() throws Exception {
        try (Connection connection = DriverManager.getConnection(
                SQL_SERVER.getJdbcUrl(), SQL_SERVER.getUsername(), SQL_SERVER.getPassword());
             Statement statement = connection.createStatement()) {
            crearEsquemaAnterior(statement);
            ejecutarMigracion(statement);

            assertEquals(1, contar(statement, "SELECT COUNT(*) FROM dbo.pedidos"));
            assertEquals(1, contar(statement, "SELECT COUNT(*) FROM dbo.detalles_pedido"));
            assertEquals(1, contar(statement, "SELECT COUNT(*) FROM dbo.pagos"));
            assertEquals("RECIBIDO", texto(statement,
                    "SELECT estado FROM dbo.pedidos WHERE id = 42"));
            assertEquals("COMPLETADO", texto(statement,
                    "SELECT estado FROM dbo.pagos WHERE id = 15"));
            assertEquals("25.00", texto(statement,
                    "SELECT CONVERT(varchar(32), monto_total) FROM dbo.pagos WHERE id = 15"));

            assertNull(valor(statement, """
                    SELECT detalle_faltante_id
                    FROM dbo.pagos
                    WHERE id = 15
                    """));
            assertNull(valor(statement, """
                    SELECT motivo_solicitud_reembolso
                    FROM dbo.pagos
                    WHERE id = 15
                    """));
            assertNotNull(valor(statement, """
                    SELECT COL_LENGTH(N'dbo.pagos', N'solicitado_por')
                    """));
            assertNotNull(valor(statement, """
                    SELECT COL_LENGTH(N'dbo.pagos', N'fecha_solicitud_reembolso')
                    """));
            assertEquals(1, contar(statement, """
                    SELECT COUNT(*)
                    FROM sys.foreign_keys
                    WHERE name = N'FK_pagos_detalles_pedido_detalle_faltante'
                    """));

            ejecutarMigracion(statement);
            assertEquals(1, contar(statement, "SELECT COUNT(*) FROM dbo.pagos"));
            assertEquals(1, contar(statement, """
                    SELECT COUNT(*)
                    FROM sys.foreign_keys
                    WHERE name = N'FK_pagos_detalles_pedido_detalle_faltante'
                    """));
        }
    }

    private void crearEsquemaAnterior(Statement statement) throws Exception {
        statement.execute("""
                CREATE TABLE dbo.pedidos (
                    id bigint NOT NULL PRIMARY KEY,
                    codigo_corto nvarchar(10) NOT NULL,
                    fecha_creacion datetime2(6) NOT NULL,
                    cliente_o_mesa nvarchar(100) NOT NULL,
                    estado nvarchar(30) NOT NULL,
                    total decimal(10,2) NOT NULL,
                    fecha_hora datetime2(6) NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE dbo.productos (
                    id bigint NOT NULL PRIMARY KEY,
                    nombre nvarchar(100) NOT NULL
                )
                """);
        statement.execute("""
                CREATE TABLE dbo.detalles_pedido (
                    id bigint NOT NULL PRIMARY KEY,
                    pedido_id bigint NOT NULL REFERENCES dbo.pedidos(id),
                    producto_id bigint NOT NULL REFERENCES dbo.productos(id),
                    cantidad int NOT NULL,
                    precio_unitario decimal(10,2) NOT NULL,
                    subtotal decimal(10,2) NOT NULL,
                    notas nvarchar(255) NULL
                )
                """);
        statement.execute("""
                CREATE TABLE dbo.pagos (
                    id bigint NOT NULL PRIMARY KEY,
                    pedido_id bigint NOT NULL UNIQUE REFERENCES dbo.pedidos(id),
                    monto_total decimal(10,2) NOT NULL,
                    monto_recibido decimal(10,2) NULL,
                    cambio decimal(10,2) NULL,
                    metodo_pago nvarchar(30) NOT NULL,
                    estado nvarchar(30) NOT NULL,
                    fecha_hora datetime2(6) NOT NULL,
                    fecha_reembolso datetime2(6) NULL,
                    motivo_reembolso nvarchar(255) NULL
                )
                """);
        statement.execute("""
                INSERT INTO dbo.pedidos (
                    id, codigo_corto, fecha_creacion, cliente_o_mesa, estado, total, fecha_hora
                ) VALUES (
                    42, N'ABC123', '2026-11-01T10:00:00', N'Mesa 4',
                    N'RECIBIDO', 25.00, '2026-11-01T10:00:00'
                )
                """);
        statement.execute("""
                INSERT INTO dbo.productos (id, nombre)
                VALUES (7, N'Producto histórico')
                """);
        statement.execute("""
                INSERT INTO dbo.detalles_pedido (
                    id, pedido_id, producto_id, cantidad, precio_unitario, subtotal, notas
                ) VALUES (81, 42, 7, 1, 25.00, 25.00, NULL)
                """);
        statement.execute("""
                INSERT INTO dbo.pagos (
                    id, pedido_id, monto_total, monto_recibido, cambio,
                    metodo_pago, estado, fecha_hora, fecha_reembolso, motivo_reembolso
                ) VALUES (
                    15, 42, 25.00, 25.00, 0,
                    N'EFECTIVO', N'COMPLETADO', '2026-11-01T10:01:00', NULL, NULL
                )
                """);
    }

    private void ejecutarMigracion(Statement statement) throws Exception {
        String migration;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(
                "db/migrations/20261202_01__add_missing_product_refund_request.sql")) {
            if (input == null) {
                throw new IllegalStateException("No se encontró la migración HU-13");
            }
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        for (String batch : migration.split("(?im)^\\s*GO\\s*$")) {
            if (!batch.isBlank()) {
                statement.execute(batch);
            }
        }
    }

    private int contar(Statement statement, String query) throws Exception {
        try (ResultSet result = statement.executeQuery(query)) {
            result.next();
            return result.getInt(1);
        }
    }

    private String texto(Statement statement, String query) throws Exception {
        Object value = valor(statement, query);
        return value == null ? null : value.toString();
    }

    private Object valor(Statement statement, String query) throws Exception {
        try (ResultSet result = statement.executeQuery(query)) {
            result.next();
            return result.getObject(1);
        }
    }
}
