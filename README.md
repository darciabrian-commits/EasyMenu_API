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

Los scripts se ejecutan manualmente en SQL Server (por ejemplo, con SQL Server Management Studio o `sqlcmd`). No hay un framework de migraciones que los ejecute automáticamente.

### Rollback

`src/main/resources/db/migrations/20261117_01__drop_pedido_idempotencia.sql` es un rollback separado, **no** un paso de instalación. Elimina la tabla y el historial de idempotencia; detener los escritores y respaldar antes de usarlo. No existe en este repositorio un rollback para las columnas de reembolso.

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
