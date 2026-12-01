# Arquitectura

## Decisión

**API REST backend monolítico modular, paquete por funcionalidad**, con Spring Boot 4 y PostgreSQL. El frontend es un proyecto aparte que consume esta API. No hay microservicios.

Capas dentro de cada módulo:

```
Controller (REST + DTOs)  →  Service (reglas de negocio y @Transactional)  →  Repository (JPA / JDBC)
```

Las reglas de negocio viven **solo** en los servicios (y en clases puras de cálculo que los servicios usan). Los controladores no calculan nada; los repositorios no deciden nada.

Tres decisiones que se salen de lo habitual:

1. **Reportes sin JPA.** El módulo `reporte` usa `JdbcClient` con SQL directo (ver [consultas-sql.md](consultas-sql.md)) y `record` como resultado.
2. **El stock tiene un solo dueño.** La columna `productos.stock` solo la modifica el módulo `inventario` (RN-20). El módulo `producto` nunca escribe stock, ni siquiera el inicial (ver "Stock inicial").
3. **Comunicación entre módulos por eventos cuando la dependencia iría al revés.** Un evento lo publica el módulo de menor nivel y lo escucha el de mayor nivel, así no hay ciclos.

## Estructura de carpetas

```
papeleria/
├── AGENTS.md                     # instrucciones para OpenCode
├── pom.xml
├── docker-compose.yml            # PostgreSQL 16
├── .env.example
├── .github/workflows/            # CI/CD (ver docs/09 cuando exista)
├── docs/                         # esta documentación
├── ops/
│   └── backup/pg_dump_diario.sh  # RNF-06: copias diarias, 30 días
└── src/
    ├── main/
    │   ├── java/com/soledad/inventariopapeleria/
    │   │   ├── InventarioApplication.java      # fija TimeZone America/Bogota
    │   │   ├── compartido/                     # sin lógica de negocio
    │   │   │   ├── Pesos.java                  # formato COP y redondeo (RN-02, RN-03)
    │   │   │   └── ZonaHoraria.java
    │   │   ├── error/                          # @RestControllerAdvice y excepciones
    │   │   ├── configuracion/                  # parámetros del negocio (RF-45, RF-46)
    │   │   ├── usuario/                        # usuarios, roles, SecurityConfig, AdminInicialRunner
    │   │   ├── auditoria/                      # RN-45
    │   │   ├── producto/
    │   │   │   ├── api/                        # controladores y DTOs
    │   │   │   ├── servicio/                   # ProductoService, HistorialPreciosService
    │   │   │   ├── dominio/                    # Producto, Categoria, TarifaIva, Unidad, ProductoCreado (evento)
    │   │   │   └── repositorio/
    │   │   ├── proveedor/
    │   │   ├── codigo/                         # ZXing: lectura de foto y etiquetas
    │   │   │   ├── NormalizadorCodigo.java     # UPC-A → EAN-13 (RN-14)
    │   │   │   └── GeneradorCodigoInterno.java # prefijo 2 + dígito de control (RN-15)
    │   │   ├── catalogo/                       # cliente de Open Products Facts (timeout, falla suave)
    │   │   ├── inventario/
    │   │   │   ├── api/
    │   │   │   ├── servicio/
    │   │   │   │   ├── InventarioService.java          # única puerta para cambiar stock
    │   │   │   │   ├── StockInicialListener.java       # escucha ProductoCreado (RN-20)
    │   │   │   │   ├── CompraService.java
    │   │   │   │   ├── ConteoFisicoService.java        # sesiones en servidor (RN-46)
    │   │   │   │   └── CalculadoraCostoPromedio.java   # RN-23, pura
    │   │   │   ├── dominio/                    # MovimientoInventario, TipoMovimiento, Compra, ConteoSesion, ConteoDetalle
    │   │   │   └── repositorio/
    │   │   │       └── StockRepository.java    # UPDATE ... WHERE stock >= :cantidad
    │   │   ├── venta/
    │   │   │   ├── api/                        # VentaController, CajaController
    │   │   │   ├── servicio/
    │   │   │   │   ├── VentaService.java       # confirmar() y anular(), @Transactional
    │   │   │   │   ├── CajaService.java        # apertura, cierre, cuadre
    │   │   │   │   ├── ConsecutivoService.java # RN-31
    │   │   │   │   ├── CalculadoraVenta.java   # IVA, descuentos, cambio (pura)
    │   │   │   │   └── TirillaService.java
    │   │   │   ├── dominio/                    # Venta, DetalleVenta, PagoVenta, Caja, MedioPago
    │   │   │   └── repositorio/
    │   │   ├── cliente/
    │   │   └── reporte/
    │   │       ├── api/
    │   │       ├── consulta/                   # una clase por reporte (JdbcClient)
    │   │       └── exportacion/                # ExportadorExcel, ExportadorPdf (genéricos)
    │   └── resources/
    │       ├── application.properties
    │       ├── application-dev.properties
    │       └── db/migration/                   # V1, V2, ... (Flyway)
    └── test/java/com/soledad/inventariopapeleria/
        ├── unitarias/                          # calculadoras y generadores (sin Spring)
        ├── integracion/                        # Testcontainers + PostgreSQL real
        └── arquitectura/                       # verifica dependencias entre módulos
```

El backend **no sirve archivos estáticos**. Todo el contrato con el frontend es la API REST documentada con OpenAPI.

## Dependencias permitidas entre módulos

| Módulo | Puede usar | No debe usar |
|---|---|---|
| `venta` | `producto`, `inventario`, `cliente`, `configuracion`, `usuario` | modificar `productos.stock` directamente |
| `inventario` | `producto`, `proveedor`, `usuario` | `venta` |
| `producto` | `proveedor`, `configuracion` | `inventario`, `venta` |
| `reporte` | solo lectura por SQL | servicios de otros módulos |
| `compartido`, `error` | nadie los restringe | lógica de negocio |

La dependencia va en un solo sentido: `venta → inventario → producto`. Si `producto` llamara a `inventario` habría un ciclo. Se verifica automáticamente con **ArchUnit** en `test/.../arquitectura/`.

### Reglas ArchUnit

Las tres primeras ya existen. Las dos últimas se agregan para cerrar el hueco del stock:

1. Sin ciclos entre módulos.
2. `producto` no depende de `inventario` ni de `venta`.
3. `inventario` no depende de `venta`.
4. Solo `inventario` puede depender de `StockRepository`.
5. Los controladores no dependen de clases del paquete `dominio` como tipo de retorno ni de parámetro (las entidades no salen por la API).

La entidad `Producto` mapea la columna `stock` con `insertable = false, updatable = false`. PostgreSQL asigna el cero inicial y `InventarioService` usa las actualizaciones de `StockRepository` para registrar cambios de stock y su kárdex en la misma transacción, incluidas las compras.

## Stock inicial (RN-20)

Al crear un producto con stock inicial, `ProductoService.crear` **no escribe el stock**. Publica un evento `ProductoCreado(productoId, stockInicial, usuario)` que `StockInicialListener` (módulo `inventario`) recibe de forma síncrona y convierte en una llamada a `InventarioService`, que registra el movimiento `STOCK_INICIAL`. El listener corre dentro de la misma transacción: si falla, no se crea el producto. La dirección de la dependencia se mantiene (`inventario → producto`).

## Dónde vive cada regla crítica

| Regla | Clase | Cómo se cumple |
|---|---|---|
| RN-19 stock no negativo | `StockRepository` | `UPDATE ... WHERE stock >= :cantidad`, más el `CHECK` de la BD |
| RN-20 kárdex siempre | `InventarioService` | Centraliza los cambios de stock y registra los movimientos, incluido `STOCK_INICIAL` |
| RN-31 consecutivo sin saltos | `ConsecutivoService` | `UPDATE ... RETURNING` dentro de la transacción de la venta |
| RN-37 venta atómica | `VentaService.confirmar()` | Un solo `@Transactional`: consecutivo, detalles, pagos, descuento de stock |
| RN-47 anulación solo con caja abierta | `VentaService.anular()` | Rechaza con error de negocio si la caja de la venta está `CERRADA` |
| RN-11 IVA | `TarifaIva` + `CalculadoraVenta` | Clases puras, probadas con tablas de casos |
| RN-23 costo promedio | `CalculadoraCostoPromedio` | Función pura invocada por `CompraService` |
| RN-46 conteo físico | `ConteoFisicoService` | Sesión persistida; aplicar = una sola transacción de ajustes |
| RN-44 / RN-48 permisos | `SecurityConfig` y `ProductoService` | Costos y utilidad solo `ADMIN`, que también fija precios y activa productos. Los DTOs para otros roles no incluyen costo. |
| RN-49 sesión y CSRF | `SecurityConfig` | CSRF con `CookieCsrfTokenRepository`, cookie `SameSite`, CORS por variable de entorno |
| RN-39 zona horaria | `application.properties` + `InventarioApplication` | `America/Bogota` en JVM, Hibernate y Jackson |

## Gestión de productos inactivos

`POST /api/producto` crea un producto inactivo con `precioVenta: null` para `BODEGUERO`. Si envía un precio en el alta, la API devuelve 403. `ADMIN` puede consultar los pendientes en `GET /api/producto/inactivos`, fijar el precio en `PUT /api/producto/{id}/precio` y activar en `PUT /api/producto/{id}/activar`.

`ADMIN` y `BODEGUERO` pueden inactivar con `PUT /api/producto/{id}/inactivar`. Los productos inactivos quedan fuera del listado y las búsquedas normales. `DELETE /api/producto/{id}` devuelve 405 (RN-17).

## Sesiones de conteo físico

Los operadores de inventario (`ADMIN` y `BODEGUERO`) usan la ruta base `/api/inventario/conteo-fisico/sesiones`.

| Método y ruta relativa | Operación |
|---|---|
| `POST` a la ruta base | Abrir la única sesión activa. |
| `GET /abierta` | Retomar la sesión abierta y ver sus diferencias. |
| `GET /{id}` | Consultar una sesión y sus capturas. |
| `POST /{id}/productos/{productoId}` | Enviar `cantidadContada`. Cada nuevo conteo del producto reemplaza su captura y toma el saldo del momento. |
| `POST /{id}/aplicar` | Aplicar los ajustes y cerrar la sesión. |
| `POST /{id}/cancelar` | Cerrar la sesión conservando las capturas. |

Registrar o consultar capturas permite que continúen las ventas. Al aplicar, el servicio reserva los saldos a ajustar sin esperar a movimientos en curso. Si un saldo está ocupado, la sesión sigue abierta y se puede volver a aplicar. Si una venta dejó saldo insuficiente para un ajuste negativo, todos los ajustes se revierten y se puede volver a contar el producto.

## Seguridad y frontend separado

El frontend consume la API con la cookie de sesión `JSESSIONID` (RN-49). Debe usar `credentials: 'include'` y llamar a `GET /api/auth/csrf` antes del login. La respuesta emite la cookie legible `XSRF-TOKEN` y devuelve su valor en la cabecera `X-XSRF-TOKEN`, que también puede leer un frontend en un origen autorizado. Enviar ese valor en la cabecera `X-XSRF-TOKEN` de cada solicitud que modifique estado, incluidos login y logout. Un login o logout exitoso borra la cookie del token. Volver a consultar `GET /api/auth/csrf` antes de la siguiente escritura.

`JSESSIONID` usa `HttpOnly` y `SameSite=Lax`. En producción, activar `SPRING_PROFILES_ACTIVE=prod` y servir por HTTPS para usar las cookies `Secure`. Mantener frontend y API en el mismo sitio. Si usan orígenes distintos, configurar `CORS_ORIGENES` como una lista de orígenes exactos separados por coma, por ejemplo `https://app.papeleria.co,https://caja.papeleria.co`. Con la lista vacía solo se admiten solicitudes de navegador del mismo origen.

Swagger UI y `/v3/api-docs` se habilitan con `SPRING_PROFILES_ACTIVE=dev`. Para probar operaciones de escritura desde Swagger UI, ejecutar primero `GET /api/auth/csrf` para que la UI pueda leer la cookie. El perfil `prod` bloquea el acceso a Swagger y OpenAPI.

## Convenciones de código

- Nombres de clases, métodos y tablas en español, como en el esquema (`VentaService`, `confirmar`, `detalle_venta`).
- DTOs como `record`. Las entidades JPA nunca salen por la API.
- Valores fijos (rol, tarifa de IVA, unidad, medio de pago, tipo de movimiento) como `enum` con `@Enumerated(EnumType.STRING)`, coherentes con los `CHECK` del esquema.
- Dinero como `BigDecimal` con escala 0 (o `long`), nunca `double` ni `float`.
- Errores de negocio con excepciones propias, traducidas a respuestas HTTP en `error/`. Mensajes en español de Colombia (RNF-03).
- Cada regla de negocio implementada lleva su código en un comentario o en el nombre de la prueba: `// RN-19`.
