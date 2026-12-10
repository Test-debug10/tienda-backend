# Videogiochis — Tienda Backend (Spring Boot API)

API RESTful construida con **Spring Boot**, **Spring Security + JWT**, **Spring Data JPA** y **PostgreSQL** para la plataforma de comercio electrónico **Videogiochis**. Gestiona el catálogo de productos y categorías, la autenticación y control de acceso por roles, el procesamiento de órdenes, la actualización transaccional de stock y la integración de pagos en línea con **Transbank Webpay Plus**.

## Dominio y acceso

* **Dominio público en producción (HTTPS / SSL):** `https://videogiochis.duckdns.org`
* **API Base URL en producción:** `https://videogiochis.duckdns.org/api/v1` (enrutada vía Nginx hacia `http://127.0.0.1:8080`)
* **IP elástica AWS EC2:** `52.5.171.74`
* **Documentación interactiva Swagger UI / OpenAPI 3:** `http://52.5.171.74:8080/swagger-ui/index.html` (esquema JSON en `/v3/api-docs`)

## Stack tecnológico y dependencias principales

* **Java 17+ / Spring Boot 3:** Web, Spring Security, Spring Data JPA (Hibernate) y Bean Validation.
* **Autenticación y Seguridad:** JSON Web Tokens (**JWT** con `jjwt`) y cifrado de contraseñas con **BCrypt**.
* **Base de Datos:** **PostgreSQL** (`org.postgresql:postgresql`) en producción y H2 en memoria para perfiles de prueba aislados.
* **Documentación API:** **Springdoc OpenAPI (`springdoc-openapi-starter-webmvc-ui`)**.
* **Pasarela de Pagos — Transbank SDK (`cl.transbank:transbank-sdk-java`):** Se integró el SDK oficial de Transbank para Java (`WebpayPlus.Transaction`), permitiendo crear transacciones de pago (`create`) enviando `buy_order`, `session_id`, `amount` y `return_url`, recibir el `webpay_token` de sesión y confirmar el estado del pago (`commit`) tras el retorno del cliente. Al aprobarse la transacción (`AUTHORIZED`), el backend registra el `codigo_autorizacion`, actualiza la orden a estado `PAGADA` y descuenta el inventario de forma atómica.

## Arquitectura y endpoints principales

* `POST /api/v1/auth/login` y `POST /api/v1/auth/refresh`: Autenticación con JWT y renovación de tokens.
* `GET /api/v1/auth/me`: Obtención del perfil y rol del usuario autenticado.
* `/api/v1/productos` y `/api/v1/categorias`: Gestión del catálogo (lectura pública; creación, edición y eliminación protegidas para rol `ADMIN`).
* `/api/v1/ordenes`: Creación de órdenes (`POST`), consulta de historial por usuario o administración (`GET`), inicio de transacción Webpay y confirmación de retorno (`commit`), persistiendo tanto la cabecera (`ordenes`) como los ítems comprados (`detalle_orden`).
* `/api/v1/usuarios`: Administración de cuentas y roles (`ADMIN`, `VENDEDOR`, `CLIENTE`).

### Cuentas de prueba configuradas

| Rol | Correo | Contraseña | Permisos en API |
|---|---|---|---|
| Administrador | `admin@duoc.cl` | `Admin1234@` | Acceso total a productos, categorías, órdenes y usuarios |
| Vendedor | `vendedor@duoc.cl` | `Vendedor123@` | Consulta de productos y órdenes (sin permisos de escritura) |
| Cliente | `cliente@gmail.com` | `Cliente123@` | Creación de órdenes, pago con Webpay y consulta de sus compras |

## Ejecución local y pruebas unitarias

```sh
# Compilar y levantar el servidor local en puerto 8080
./mvnw spring-boot:run

# Ejecutar la suite completa de pruebas unitarias e integración
mvn test
```

* **Pruebas Unitarias (JUnit 5 + Mockito):** Validan la lógica de negocio de servicios, cálculo de totales, control de roles, manejo de tokens JWT y flujo de creación/confirmación de transacciones de Webpay mediante mocks.
* **Pruebas de Integridad en Base de Datos (`RestriccionesBdTest`):** Verifican que PostgreSQL rechace registros inválidos (`stock < 0`, `precio <= 0`, `cantidad <= 0`) mediante restricciones `CHECK` y llaves foráneas.

## Despliegue en Producción (AWS EC2) y conexión SSH

El backend se ejecuta empaquetado (`tienda-backend.jar`) sobre una instancia **AWS EC2 (Amazon Linux 2023)** gestionado con `systemd`, detrás de **Nginx** como proxy inverso con certificado SSL para `videogiochis.duckdns.org` y conectado a **PostgreSQL** (`carrito_compras`).

```sh
# 1. Conectarse por SSH a la instancia EC2
ssh -i ruta/a/tu-llave.pem ec2-user@52.5.171.74

# 2. Verificar el proceso activo del backend y el estado de PostgreSQL / Nginx
ps aux | grep tienda-backend.jar | grep -v grep
sudo systemctl status postgresql nginx

# 3. Revisar logs en tiempo real del backend
tail -f backend.log

# 4. Auditar las tablas y órdenes pagadas con Webpay en PostgreSQL
sudo -u postgres psql -d carrito_compras -c "\dt"
sudo -u postgres psql -d carrito_compras -c "SELECT id, correo, estado, total, buy_order, codigo_autorizacion, webpay_token FROM ordenes ORDER BY id DESC LIMIT 5;"
sudo -u postgres psql -d carrito_compras -c "SELECT id, nombre, precio, stock FROM productos ORDER BY id;"
```

## Validaciones y restricciones en PostgreSQL

| Tabla | Restricción |
|---|---|
| `productos` | `precio > 0`, `precio_oferta IS NULL OR precio_oferta > 0`, `stock >= 0`, `stock_critico >= 0`, `codigo` UNIQUE |
| `detalle_orden` | `cantidad > 0`, `precio_unitario > 0`, `subtotal = cantidad * precio_unitario` |
| `ordenes` | `total >= 0`, almacenamiento de `buy_order`, `codigo_autorizacion` y `webpay_token` |
| `usuarios` | `run` y `correo` UNIQUE, contraseñas cifradas con BCrypt |
| Relaciones | Llaves foráneas `productos → categorias`, `ordenes → usuarios`, `detalle_orden → ordenes` y `productos` |
