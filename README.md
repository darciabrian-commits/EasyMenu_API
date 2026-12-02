# EasyMenu API

API REST de EasyMenu, desarrollada con Spring Boot y Java.

## Requisitos

- JDK 17.
- Maven 3.9 o posterior (el contenedor de construcción usa Maven 3.9).
- SQL Server accesible desde la API.
- Docker, solo si se desea construir la imagen o ejecutar las pruebas de integración con SQL Server.

Versiones declaradas: Java 17, Spring Boot 3.5.9, springdoc OpenAPI 2.8.9 y JJWT 0.11.5. La versión del controlador JDBC de SQL Server la administra el parent de Spring Boot.

## Configuración

La aplicación obtiene su configuración de variables de entorno. No guardar credenciales ni claves reales en el repositorio.

| Variable | Obligatoria | Valor/uso |
|---|---:|---|
| `DB_URL` | Sí | URL JDBC de SQL Server, por ejemplo `jdbc:sqlserver://localhost:1433;databaseName=easymenu;encrypt=true;trustServerCertificate=true` |
| `DB_USER` | Sí | Usuario de la base de datos |
| `DB_PASSWORD` | Sí | Contraseña de la base de datos |
| `JWT_SECRET` | Sí | Clave aleatoria codificada en Base64, de al menos 32 bytes al decodificar. Generar con `openssl rand -base64 32` y proporcionarla mediante el entorno |
| `PORT` | No | Puerto HTTP; predeterminado `8080` |
| `EASYMENU_INITIAL_ADMIN_EMAIL` | No | Correo para crear el administrador inicial |
| `EASYMENU_INITIAL_ADMIN_PASSWORD` | No | Contraseña del administrador inicial; debe configurarse junto con el correo |
| `CORS_ALLOWED_ORIGINS` | No | Orígenes HTTP(S) exactos, separados por comas; no incluir rutas ni comodines |
| `LOGIN_RATE_LIMIT_MAX_ATTEMPTS` | No | Solicitudes de login por cliente en la ventana; predeterminado `5` |
| `LOGIN_RATE_LIMIT_WINDOW_SECONDS` | No | Ventana de limitación del login; predeterminado `60` segundos |
| `PEDIDO_RATE_LIMIT_MAX_REQUESTS` | No | Creaciones públicas de pedidos por ventana; predeterminado `30` |
| `PEDIDO_PUBLIC_RATE_LIMIT_MAX_REQUESTS` | No | Consultas/cancelaciones públicas por ventana; predeterminado `60` |
| `PEDIDO_RATE_LIMIT_WINDOW_SECONDS` | No | Ventana para las rutas públicas de pedidos; predeterminado `60` segundos |
| `TRUSTED_PROXY_CIDRS` | No | CIDR(s) de proxies autorizados, separados por comas; vacío por defecto |

### CORS y proxies

Por compatibilidad de desarrollo se permiten `localhost` (HTTP/HTTPS y cualquier puerto) y `https://*.app.github.dev`. `CORS_ALLOWED_ORIGINS` agrega orígenes exactos de despliegue; por ejemplo, `https://web.example.com,https://mobile.example.com`. No se permite el origen comodín `*`.

El limitador de login y el de pedidos usan la IP de la conexión, salvo que esta pertenezca a un CIDR configurado en `TRUSTED_PROXY_CIDRS`. Solo entonces se interpreta `X-Forwarded-For`; configurar únicamente proxies controlados por el despliegue.

### Zona horaria

Los campos de fecha se almacenan como `LocalDateTime` y actualmente usan la zona predeterminada de la JVM; el resumen diario no fija explícitamente `America/El_Salvador`. Antes de desplegar, confirmar qué zona representan los datos ya guardados y mantenerla alineada con la JVM. No cambiar la zona ni convertir datos históricos sin validar esa convención.

## SQL Server y scripts SQL

Crear primero la base de datos y asegurar que las tablas base `dbo.pedidos` y `dbo.pagos` existan. La configuración actual de JPA usa `spring.jpa.hibernate.ddl-auto=update`; para bases existentes, revisar previamente los cambios de esquema y respaldar los datos.

Antes de habilitar una versión que utilice las columnas y la tabla correspondientes, ejecutar en la base correcta, en este orden:

1. `src/main/resources/db/migrations/20261117_01__create_pedido_idempotencia.sql`
2. `src/main/resources/db/migrations/20261117_02__add_pago_refund_columns.sql`
3. `src/main/resources/db/migrations/20261202_01__add_missing_product_refund_request.sql`

Los scripts se ejecutan manualmente en SQL Server (por ejemplo, con SQL Server Management Studio o `sqlcmd`). No hay un framework de migraciones que los ejecute automáticamente.
Antes de aplicarlos, respaldar la base correcta y comprobar el esquema; estas instrucciones no autorizan ejecutar cambios en producción. La migración HU-13 solo agrega columnas nullable y una FK nullable a `pagos`, por lo que conserva los registros previos.

### Rollback

`src/main/resources/db/migrations/20261117_01__drop_pedido_idempotencia.sql` es un rollback separado, **no** un paso de instalación. Elimina la tabla y el historial de idempotencia; detener los escritores y respaldar antes de usarlo. No existe en este repositorio un rollback para las columnas de reembolso.

## HU-13: producto faltante y reembolso

### Solicitud de Cocina o Administración

`POST /api/pedidos/{pedidoId}/solicitar-reembolso` requiere JWT y rol `COCINA` o `ADMINISTRADOR`. El usuario solicitante se toma del principal autenticado, nunca del cuerpo.

Para obtener `detallePedidoId`, Cocina y Administración pueden usar el endpoint autenticado existente `GET /api/pedidos` (también `GET /api/pedidos/{id}`); estos pedidos incluyen el identificador real del detalle en `detalles[].id`. No es el `productoId`.

Ejemplo de `GET /api/pedidos`:

```json
[
  {
    "id": 42,
    "codigoCorto": "ABC123",
    "clienteOMesa": "Mesa 4",
    "estado": "RECIBIDO",
    "total": 25.00,
    "fechaHora": "2026-12-02T18:00:00",
    "detalles": [
      {
        "id": 81,
        "productoId": 7,
        "productoNombre": "Hamburguesa",
        "cantidad": 1,
        "precioUnitario": 25.00,
        "subtotal": 25.00,
        "notas": null
      }
    ]
  }
]
```

La solicitud usa `detallePedidoId: 81` (el `id` del detalle anterior), no `productoId: 7`:

```json
{
  "detallePedidoId": 81,
  "motivo": "Producto agotado antes de preparar el pedido"
}
```

`detallePedidoId` debe identificar un detalle perteneciente al pedido de la ruta. `motivo` es obligatorio, se recortan espacios externos y admite hasta 255 caracteres.

La respuesta HTTP `200` informa el estado de pedido y pago, el detalle afectado, motivo, usuario autenticado y fecha:

```json
{
  "pedidoId": 42,
  "detallePedidoId": 81,
  "estadoPedido": "PENDIENTE_REEMBOLSO",
  "estadoPago": "COMPLETADO",
  "motivo": "Producto agotado antes de preparar el pedido",
  "solicitadoPor": "cocina@easymenu.com",
  "fechaSolicitud": "2026-12-02T18:00:00"
}
```

Solo se acepta un pago `COMPLETADO` cuyo pedido esté `RECIBIDO`, `EN_PREPARACION`, `LISTO` o `ENTREGADO`. La operación bloquea el pedido y el pago en una transacción, impide una segunda solicitud y cambia únicamente el pedido a `PENDIENTE_REEMBOLSO`; el pago sigue `COMPLETADO` hasta la resolución.

### Recuperar solicitudes pendientes

Web no depende de la respuesta del POST para conservar el caso. Caja y Administración pueden volver a consultar el endpoint administrativo existente `GET /api/pagos` (o `GET /api/pagos/{pagoId}` / `GET /api/pagos/pedido/{pedidoId}`) después de reiniciar o cerrar sesión. La lista se filtra por `estadoPedido: "PENDIENTE_REEMBOLSO"`. Estos endpoints requieren JWT y rol `CAJERO` o `ADMINISTRADOR`; no son públicos.

Ejemplo de elemento en `GET /api/pagos`:

```json
{
  "id": 15,
  "pedidoId": 42,
  "clienteOMesa": "Mesa 4",
  "montoTotal": 25.00,
  "montoRecibido": 25.00,
  "cambio": 0.00,
  "metodoPago": "EFECTIVO",
  "estado": "COMPLETADO",
  "estadoPedido": "PENDIENTE_REEMBOLSO",
  "fechaHora": "2026-12-02T18:00:00",
  "motivoReembolso": null,
  "detalleFaltanteId": 81,
  "productoFaltanteId": 7,
  "productoFaltanteNombre": "Hamburguesa",
  "motivoSolicitudReembolso": "Producto agotado antes de preparar el pedido",
  "solicitadoPor": "cocina@easymenu.com",
  "fechaSolicitudReembolso": "2026-12-02T18:01:00"
}
```

El DTO administrativo de pagos añade estos campos de forma compatible; para pagos históricos o reembolsos manuales sin solicitud HU-13, los metadatos de solicitud son `null`.

### Resolución en Caja o Administración

El reembolso completo continúa usando `PATCH /api/pagos/{pagoId}/reembolsar?motivo={motivo}` con rol `CAJERO` o `ADMINISTRADOR`. Al aceptar el pago completado, se guardan `fechaReembolso` y `motivoReembolso`, y ambos estados pasan a `REEMBOLSADO`.

Ejemplo:

```http
PATCH /api/pagos/15/reembolsar?motivo=Reembolso%20autorizado%20por%20Caja
Authorization: Bearer <JWT de Caja o Administración>
```

La respuesta mantiene el DTO de pago:

```json
{
  "id": 15,
  "pedidoId": 42,
  "clienteOMesa": "Mesa 4",
  "montoTotal": 25.00,
  "montoRecibido": 25.00,
  "cambio": 0.00,
  "metodoPago": "EFECTIVO",
  "estado": "REEMBOLSADO",
  "estadoPedido": "REEMBOLSADO",
  "fechaHora": "2026-12-02T18:00:00",
  "motivoReembolso": "Reembolso autorizado por Caja",
  "detalleFaltanteId": 81,
  "productoFaltanteId": 7,
  "productoFaltanteNombre": "Hamburguesa",
  "motivoSolicitudReembolso": "Producto agotado antes de preparar el pedido",
  "solicitadoPor": "cocina@easymenu.com",
  "fechaSolicitudReembolso": "2026-12-02T18:01:00"
}
```

La solicitud original (detalle, motivo, responsable y fecha) se conserva y sigue disponible en las consultas administrativas.

### Decisiones de implementación

- El reembolso es por el total del pedido; no se introducen reembolsos parciales ni pasarelas.
- Se admite una sola solicitud por pedido.
- Cada solicitud señala exactamente un detalle faltante mediante `detallePedidoId`.
- Se admite `ENTREGADO`, coherente con el flujo manual existente, que ya permite reembolsar un pedido entregado.
- Solo se acepta un pago `COMPLETADO` cuyo pedido esté `RECIBIDO`, `EN_PREPARACION`, `LISTO` o `ENTREGADO`. La operación bloquea el pedido y el pago en una transacción y cambia únicamente el pedido a `PENDIENTE_REEMBOLSO`; el pago sigue `COMPLETADO` hasta la resolución.

Errores del endpoint de solicitud:

| HTTP | Significado |
|---:|---|
| `400` | JSON/campos inválidos, pago ausente/no completado, detalle ajeno al pedido o estado no elegible |
| `403` | Sin autenticación o rol distinto de `COCINA`/`ADMINISTRADOR` |
| `404` | No existe el pedido |
| `409` | Ya existe una solicitud de reembolso para el pedido |
| `500` | Error inesperado |

El cuerpo de error mantiene el contrato de la API: `{"estado":400,"mensaje":"...","fecha":"..."}`.

### Consulta pública para Mobile

Se conservan las rutas y la forma JSON existente de `GET /api/pedidos/codigo/{codigoCorto}`. Los campos `id`, `clienteOMesa`, `detalles[].id`, `detalles[].productoId` y `detalles[].notas` se envían como `null`; los campos de estado, código corto, nombre/cantidad de producto, precios, subtotal y total permanecen disponibles para Mobile. En particular, el cliente puede mostrar `estado` (`PENDIENTE_REEMBOLSO` o `REEMBOLSADO`) como información segura del reembolso, sin motivo interno, usuario solicitante, IDs internos ni datos de pago. Esta ruta no expone metadatos de solicitud ni habilita acciones administrativas.

Ejemplo de `GET /api/pedidos/codigo/ABC123`:

```json
{
  "id": null,
  "codigoCorto": "ABC123",
  "clienteOMesa": null,
  "estado": "PENDIENTE_REEMBOLSO",
  "total": 25.00,
  "fechaHora": "2026-12-02T18:00:00",
  "detalles": [
    {
      "id": null,
      "productoId": null,
      "productoNombre": "Hamburguesa",
      "cantidad": 1,
      "precioUnitario": 25.00,
      "subtotal": 25.00,
      "notas": null
    }
  ]
}
```

## Administrador inicial

Si la tabla de usuarios está vacía, configurar conjuntamente `EASYMENU_INITIAL_ADMIN_EMAIL` y `EASYMENU_INITIAL_ADMIN_PASSWORD` antes del primer arranque. La contraseña se guarda cifrada; no se imprime ni se incluye en comandos versionados. El inicializador no crea otro administrador si ya existen usuarios.

## Compilar, probar y ejecutar

Desde la raíz del repositorio:

```bash
mvn clean test
mvn package -DskipTests
mvn spring-boot:run
```

La aplicación requiere las variables de SQL Server y `JWT_SECRET` configuradas en el entorno. La documentación OpenAPI queda disponible en `/swagger-ui.html` y `/v3/api-docs`.

Las pruebas unitarias/repositorio usan H2 en memoria. Las pruebas SQL Server usan Testcontainers y Docker; no deben configurarse para apuntar a una base de datos real.

## Docker

Construir la imagen desde la raíz:

```bash
docker build -t easymenu-api .
```

El contenedor escucha en el puerto `8080`. Al ejecutarlo, proporcionar las variables de entorno requeridas y el acceso de red a SQL Server. El Dockerfile compila con `-DskipTests`; ejecutar `mvn clean test` por separado antes de publicar la imagen.
