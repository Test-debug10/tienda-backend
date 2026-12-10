# Videogiochis — Tienda En Línea

Plataforma de comercio electrónico construida con **React** y **Vite** para la tienda **Videogiochis**, desplegada en **AWS EC2** con dominio `https://videogiochis.duckdns.org` e integración con **Transbank Webpay**. Incluye catálogo con filtros, carrito de compras, checkout con Webpay, páginas de productos y blog, registro y autenticación de usuarios con JWT, y paneles de administración/gestión.

## Dominio y accesos principales

- **Sitio productivo (HTTPS):** `https://videogiochis.duckdns.org`
- **Acceso directo por IP elástica (HTTP):** `http://52.5.171.74` (API en `/api/v1`)
- **Swagger UI / OpenAPI 3:** `http://52.5.171.74:8080/swagger-ui/index.html` (esquema JSON en `/v3/api-docs`)

## Desarrollo local

```sh
npm install
npm run dev
```

Validaciones:

```sh
npm run lint
npm run test:run
npm run build
```

Para ejecutar las pruebas en modo watch durante el desarrollo:

```sh
npm test
```

Para ejecutar las pruebas de navegador en Chromium real con Playwright:

```sh
npm run test:browser
```

La suite habitual usa **Vitest** con `jsdom`; las pruebas `*.browser.test.jsx` corren en Chromium. Los matchers de `@testing-library/jest-dom` y la limpieza de React Testing Library se configuran en `src/test/setup.js`.

### Pruebas unitarias y de integración en el Frontend

El proyecto cuenta con múltiples niveles de pruebas para validar componentes, estado, servicios, utilidades y flujos de usuario:

- **Vitest + React Testing Library (`src/test/*.test.jsx` / `*.test.js`):** Cubren renderizado, interacción de usuario, navegación, carrito, checkout y funciones utilitarias (`npm run test:run` o `npm test`).
- **Playwright (`npm run test:browser`):** Pruebas end-to-end / de navegador en Chromium real (`*.browser.test.jsx`).
- **Jasmine + Karma (`src/specs/*.spec.js`):** Pruebas organizadas por categorías (`renderizado`, `props`, `estado`, `eventos`, `mocks-api` con `spyOn` de Jasmine y `utilidades`), ejecutables con:

```sh
npm run test:karma
```

Al finalizar `npm run test:karma`, se genera el reporte de cobertura en `coverage/karma/html/index.html` mediante `karma.conf.cjs` (`esbuild` para compilar JSX e Istanbul para instrumentar `src`).

## Integración con el backend y Transbank Webpay

El frontend consume la API REST del proyecto **tienda-backend** (**Spring Boot** + **JWT**), disponible en [https://github.com/Test-debug10/tienda-backend](https://github.com/Test-debug10/tienda-backend).

Hay distintas formas de ejecutar y probar el frontend:

| Modo / Comando | URL Base / API | Cuándo usarlo |
|---|---|---|
| Producción HTTPS (`Nginx` + DuckDNS) | `https://videogiochis.duckdns.org` (API en `/api/v1`) | Uso productivo y pruebas reales de flujo / Webpay con HTTPS |
| Producción AWS EC2 (`Nginx` IP) | `http://52.5.171.74` (API en `/api/v1`) | Frontend compilado (`dist/`) servido por Nginx y proxy hacia el puerto `8080` |
| `npm run dev:ec2` | `http://52.5.171.74:8080/api/v1` | Desarrollo local apuntando al backend en AWS EC2 |
| `npm run dev` | `http://localhost:8080/api/v1` | Desarrollo 100% local levantando el backend con `./mvnw spring-boot:run` |

La URL del modo EC2 local está configurada en `.env.ec2`, mientras que para el build servido tras Nginx se utiliza ruta relativa (`VITE_API_URL=/api/v1`).

### Cuentas de prueba

| Rol | Correo | Contraseña | Qué puede hacer |
|---|---|---|---|
| Administrador | `admin@duoc.cl` | `Admin1234@` | Gestionar productos, categorías, órdenes, usuarios y contenido |
| Vendedor | `vendedor@duoc.cl` | `Vendedor123@` | Consultar productos y órdenes (lista y detalle), sin modificar |
| Cliente | `cliente@gmail.com` | `Cliente123@` | Comprar en la tienda, pagar con Webpay y ver sus compras |

### Arquitectura del frontend y flujo de pago

- **`src/api/cliente.js`:** Instancia de **axios** con interceptor que adjunta `Authorization: Bearer <token>` y, ante un `401`, renueva el token mediante `/auth/refresh` reintentando la petición original.
- **`src/api/servicios.js`:** Centraliza las llamadas a la API (`productosApi`, `ordenesApi`, `usuariosApi`, etc.).
- **`src/context/AuthContext.jsx`:** Persiste la sesión (`sesionTienda`: token, refresh token y usuario) en `localStorage`, valida la sesión al iniciar con `GET /auth/me`, cierra sesión al expirar el refresh token y sincroniza el estado entre pestañas.
- **`src/components/RutaProtegida.jsx` y `src/utils/permisos.js`:** Controlan la visibilidad y acceso de rutas y acciones según el rol en la interfaz (respaldado siempre por la validación de roles en el backend).
- **Flujo de compra y Transbank Webpay:** Carrito → `/checkout` → creación/inicio de orden y transacción Webpay (`buy_order`, `webpay_token`, `codigo_autorizacion`) → redirección a pasarela Webpay → retorno y confirmación del estado de la orden en la base de datos → `/compra-exitosa/:id` (estado `PAGADA`) o `/compra-fallida`.

Los blogs y textos de "Nosotros" y "Contacto" continúan gestionándose en el navegador.

## Despliegue en Producción y Operación por SSH (AWS EC2)

La aplicación completa se encuentra desplegada en una instancia **AWS EC2 (Amazon Linux 2023)** (`52.5.171.74`), asociada al dominio `videogiochis.duckdns.org`:

- **Dominio y Proxy Inverso (`Nginx`):** Sirve el frontend compilado de React (`/var/www/tienda-frontend`) con soporte SPA (`try_files $uri $uri/ /index.html`), expone el dominio `videogiochis.duckdns.org` y redirige las peticiones `/api/` hacia el backend en `http://127.0.0.1:8080`.
- **Backend (`Spring Boot`):** Ejecutado en la instancia EC2 (`tienda-backend.jar` / servicio `tienda-backend.service`) en el puerto `8080`.
- **Base de Datos (`PostgreSQL`):** Base `carrito_compras` en el servidor EC2 con persistencia real de `categorias`, `productos`, `ordenes`, `detalle_orden` y `usuarios` (contraseñas cifradas con BCrypt), registrando estados de orden (`PENDIENTE`, `PAGADA`) y datos de Webpay (`buy_order`, `codigo_autorizacion`, `webpay_token`).
- **Documentación y Pruebas API (`Swagger UI` / OpenAPI 3):** Disponible en `http://52.5.171.74:8080/swagger-ui/index.html` (`POST /api/v1/auth/login` para obtener el JWT y autorizar peticiones con esquema `Bearer`).

### Conexión SSH y auditoría en la instancia EC2

Comandos para conectarse por SSH a la instancia EC2, revisar el estado de los servicios, inspeccionar logs y verificar en tiempo real las tablas y registros de PostgreSQL:

```sh
# 1. Conectarse a la instancia EC2 por SSH (reemplaza la ruta de tu clave .pem si aplica)
ssh -i /ruta/a/tu-clave.pem ec2-user@52.5.171.74

# 2. Verificar estado del servicio PostgreSQL y procesos activos del backend / Nginx
sudo systemctl status postgresql
ps aux | grep -E "tienda-backend|nginx" | grep -v grep

# 3. Revisar logs recientes del backend (útil para depurar órdenes y Webpay)
tail -n 50 ~/backend.log

# 4. Listar las tablas en la base de datos carrito_compras
sudo -u postgres psql -d carrito_compras -c "\dt"

# 5. Consultar usuarios, productos y órdenes (incluyendo estado y datos Webpay)
sudo -u postgres psql -d carrito_compras -c "SELECT id, nombre, correo, rol FROM usuarios;"
sudo -u postgres psql -d carrito_compras -c "SELECT id, nombre, precio, stock FROM productos ORDER BY id;"
sudo -u postgres psql -d carrito_compras -c "SELECT id, correo, estado, total, buy_order, codigo_autorizacion, fecha FROM ordenes ORDER BY id DESC LIMIT 10;"

# 6. Entrar a la consola interactiva de PostgreSQL (usar \x para vista expandida y \q para salir)
sudo -u postgres psql -d carrito_compras
```

## Validaciones en la base de datos

Además de las validaciones del backend, PostgreSQL aplica restricciones a nivel de motor para impedir datos inconsistentes incluso ante consultas SQL directas:

| Tabla | Restricción |
|---|---|
| `productos` | `precio > 0`, `precio_oferta IS NULL OR precio_oferta > 0`, `stock >= 0`, `stock_critico >= 0`, `codigo` UNIQUE |
| `detalle_orden` | `cantidad > 0`, `precio_unitario > 0`, `subtotal = cantidad * precio_unitario` |
| `ordenes` | `total >= 0` |
| `usuarios` | `run` y `correo` UNIQUE |
| Relaciones | Llaves foráneas `productos → categorias`, `ordenes → usuarios`, `detalle_orden → ordenes` y `productos` |

Hibernate genera los `CHECK` en tablas nuevas (anotaciones `@Check` en las entidades); para bases ya existentes las sentencias se encuentran en [`deploy/restricciones.sql`](deploy/restricciones.sql). Si la base rechaza una operación, la API responde `409`.

El control de stock opera en tres capas: el carrito en el frontend impide superar el stock disponible, el backend rechaza compras insuficientes con `409`, y PostgreSQL mantiene `CHECK (stock >= 0)` como última barrera ante concurrencia. La prueba `RestriccionesBdTest` verifica que la base rechace stock negativo, precio `0` y cantidad `0`.
