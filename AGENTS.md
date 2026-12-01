# AGENTS.md

API REST para inventario y ventas de papelería en Colombia (COP). Backend monolítico modular: Spring Boot 4.1 + Java 21 + PostgreSQL 16. Frontend aparte (este proyecto no sirve estáticos). **Fuente de verdad: `docs/`** — léela antes de implementar. No inventes reglas de negocio.

## Estado actual (verificado en código)

| Fase | Estado |
|---|---|
| 1. Base | ✅ Completa: `usuario` (login por sesión `JSESSIONID` + BCrypt RN-43, roles `ADMIN`/`CAJERO`/`BODEGUERO`, `SecurityConfig`, `AdminInicialRunner` D-4), `configuracion`, `auditoria`, `compartido` (`Pesos`), `error`, categorías, proveedores. |
| 2. Catálogo | ✅ Backend completo: `producto` (CRUD + activar/inactivar, historial de precios, búsqueda `unaccent`+`pg_trgm` RF-06), `codigo` (normalización RN-14, EAN-13 RN-15, lector ZXing RF-11/12, etiquetas RF-04), `catalogo` (Open Products Facts, falla suave RN-16). Endpoints `POST /api/codigos/decodificar`, `GET /api/codigos/{codigo}/etiqueta`. |
| 3. Inventario | ✅ Completa: `InventarioService` (`descontar`/`devolver`/`ajustar*`, kárdex, stock no negativo vía `UPDATE ... WHERE stock >= :cantidad`), `CalculadoraCostoPromedio`, `CompraService` (RF-14/15, costo promedio ponderado RN-23, rechaza factura repetida), `ConteoFisicoService` (RF-18, RN-46, sesiones persistentes), `CompraController`, kárdex, conteo físico. |
| 4. Caja | ✅ Backend completo: dominio (`Venta`, `DetalleVenta`, `PagoVenta`, `Caja`, `Consecutivo`), `ConsecutivoService` (RN-31), `CalculadoraVenta`, `VentaService` (confirmar/anular, IVA RN-11, descuentos RN-33/D-1, pagos RN-34/35, stock RN-37), `CajaService` (apertura/cierre/cuadre RN-40/41/42), `TirillaService` (HTML @page D-5), `VentaController`, `CajaController`, repos de venta/caja/pagos, `ClienteService`/controller. |
| 5. Reportes | ✅ Backend completo: módulo `reporte` con `JdbcClient` (stock bajo/agotados/por agotarse/pedido por proveedor, ventas por periodo, productos más vendidos/sin movimiento, utilidad por periodo/categoría/producto, valor inventario, cierres de caja, panel) + exportación Excel/PDF (OpenPDF `org.openpdf`). |

- 92 clases en `src/main/java`; 12 archivos de test (38 `@Test` + 1 `@ParameterizedTest`). 7 commits; el último añade gestión de producto (actualizar/activar/inactivar) y roles de seguridad.
- `V1__esquema_inicial.sql` crea **todo** el esquema (todas las fases) + config inicial + `f_unaccent`. `V2__vista_estado_stock.sql`. **No hay V3+ todavía** (ver "Alineación pendiente").
- Paquete base: `com.soledad.inventariopapeleria`.
- Las fases marcadas ✅ cuentan como "backend implementado", **no** como "criterios de `docs/07` verificados con pruebas". Eso se cierra con el trabajo de pruebas de abajo.

## Alineación pendiente entre código y docs

Los docs ya reflejan las decisiones; el código todavía no. Hacer en este orden, cada punto en su propio commit con el RN-xx en el mensaje:

1. **Seguridad (RN-49).** Hoy CSRF está desactivado. Activar `CookieCsrfTokenRepository` (cookie `XSRF-TOKEN` legible por el cliente), cookie de sesión `HttpOnly` + `Secure` en producción + `SameSite=Lax`, y CORS con orígenes desde variable de entorno (`CORS_ORIGENES`). Swagger y `/v3/api-docs` solo en el perfil `dev`. Prueba: un POST sin token CSRF devuelve 403.
2. **Stock inicial (RN-20).** `ProductoService.crear` deja de asignar `stockInicial`. Publica `ProductoCreado` y `StockInicialListener` (en `inventario`) llama a `InventarioService` para registrar `STOCK_INICIAL`. `Producto.stock` mapeado con `insertable=false, updatable=false`. Agregar las reglas 4 y 5 de ArchUnit (ver `docs/04`).
3. **Precios y bodeguero (RN-48, RN-17, RN-44).** Migración `V3`. `BODEGUERO` crea productos solo inactivos y sin precio; los endpoints de precio y de activar un producto son solo `ADMIN`. Quitar la exposición de DELETE de productos (RN-17). Prueba de matriz rol × endpoint con `spring-security-test`.
4. **Anulación (RN-47).** Implementada y verificada en integración. Solo se anula mientras la caja de la venta está abierta y el efectivo esperado excluye las ventas anuladas.
5. **Conteo físico (RN-46).** Implementada con `V4` y sesiones persistentes. D-7 se resolvió usando el stock de cada captura para calcular el ajuste.
6. **Pruebas de aceptación.** Cobertura del backend y tablas para IVA, costo promedio y consecutivo con rollback. Ver la matriz de `docs/07` para el alcance de las pruebas y las verificaciones del frontend.

## Qué falta por desarrollar

1. **Transversal:** paquete `integracion` con Testcontainers (ya está en el pom, aún no existe el código); pruebas con tablas de casos para IVA (RN-11), costo promedio (RN-23), consecutivo (RN-31) y descuentos (D-1); prueba de concurrencia de la última unidad (RN-19); pruebas de que los DTOs de `CAJERO` y `BODEGUERO` no exponen costo (RN-44, ver D-8).
2. **Decisiones pendientes:** D-1, D-4 (implementación provisional en `AdminInicialRunner`), D-5, D-6, D-8, D-9. D-2, D-3 y D-7 ya resueltas (RN-47 y RN-46).
3. **Fase 6 (futura):** facturación electrónica DIAN (fuera de v1).

## Comandos (Windows, usa el wrapper)

- `./mvnw spring-boot:run` — arrancar (requiere PostgreSQL arriba).
- `./mvnw test` — unitarias y arquitectura (`*Test`), sin Docker.
- `./mvnw verify` — todo, incluida la integración con Testcontainers (`*IT`); requiere Docker.
- `./mvnw -DskipTests package` — generar el JAR.
- No hay linter (ni checkstyle/spotless); verificación = compilación + ArchUnit + tests. *(Se agregará con el CI.)*
- BD de desarrollo: `docker-compose.yml` mapea `5435:5432` (`papeleria_db`/`app_papel`). Copia `.env.example` → `.env` (o define `DB_CLAVE`): el password del compose no coincide con el default de `application.properties`.
- **Transición:** mientras el `@SpringBootTest` de contexto no se migre a Testcontainers, `./mvnw test` sigue necesitando la BD en `localhost:5435`. Es una deuda a eliminar, no el diseño objetivo (`docs/06`).

## Gotchas del entorno

- `application.properties` y `.env.example` traen credenciales por defecto en claro (`DB_*`); nunca pongas credenciales reales en código. `.env.example` está sin trackear.
- Springdoc expone Swagger UI público en `/swagger-ui.html` y spec en `/v3/api-docs` (permitidos en `SecurityConfig`). Objetivo: solo en `dev`.
- Actuator en el pom pero sin endpoints configurados ni en `SecurityConfig`: solo `/actuator/health`, cae en `anyRequest().authenticated()` (no público).
- Auth por sesión (no JWT), errores de auth en JSON. `/api/auth/login|logout` público. **CSRF desactivado hoy; debe activarse (RN-49).** Matriz actual: `ADMIN` todo; `BODEGUERO` escribe productos/proveedores (POST/PUT/DELETE) y todo `/api/inventario/**`; `ADMIN` único que administra categorías (`/api/categoria/**` POST/PUT/DELETE) y `/api/usuario|configuracion|auditoria`. Lecturas (GET) de producto/proveedor/categoría para cualquier autenticado. **Matriz objetivo:** el bodeguero no fija precios ni activa productos (RN-48) y no hay DELETE de productos (RN-17).

## Gotchas de Spring Boot 4

- Starter web: `spring-boot-starter-webmvc` (no `starter-web`).
- Flyway: `spring-boot-starter-flyway` + `flyway-database-postgresql` (runtime).
- Jackson 3: clases en `tools.jackson.*`; anotaciones (`@JsonProperty`) siguen en `com.fasterxml.jackson.annotation`.
- Testcontainers 2.x: artefactos con prefijo `testcontainers-`, clase `org.testcontainers.postgresql.PostgreSQLContainer`.
- `pom.xml` tuvo dependencias duplicadas corregidas; evita añadir más.

## Arquitectura (docs/04) — obligatorio

Modular por funcionalidad bajo el paquete base; capas `api (Controller+DTO) → servicio (@Transactional) → dominio → repositorio`.

- Sin ciclos: `venta → inventario → producto`. `producto` NUNCA usa `inventario`/`venta`; `reporte` solo lee por SQL (`JdbcClient`, sin JPA).
- Si `producto` necesita que `inventario` reaccione a algo, publica un evento y `inventario` lo escucha; nunca al revés.
- `productos.stock` solo lo modifica `inventario` (RN-20): `InventarioService` + `StockRepository` con `UPDATE ... WHERE stock >= :cantidad` (RN-19). Esto incluye el stock inicial.
- Reglas de negocio SOLO en servicios y clases puras; controladores no calculan, repositorios no deciden.
- Dependencias verificadas con ArchUnit en `test/.../arquitectura/` (3 reglas hoy, 5 objetivo). Saltársela falla el build.

## Código (docs/04 + skills en `.agents/skills/`)

- Nombres y mensajes en español de Colombia (RNF-03). Los RN-xx se usan en comentarios, pruebas y commits. No renumerar.
- Seguir `.agents/skills/java-coding-standards/SKILL.md`, `java-springboot/SKILL.md`, `java-docs/SKILL.md`.
- DTOs como `record`; entidades JPA nunca salen por la API.
- Dinero: `BigDecimal` escala 0 o `long`, nunca `double`/`float` (RN-02). Formato es-CO `$ 12.500` en `compartido.Pesos`, una sola función (RN-03).
- Valores fijos como `enum` con `@Enumerated(EnumType.STRING)`, coherentes con los `CHECK` del esquema.
- Errores de negocio: `ErrorNegocio`/`RecursoNoEncontrado` traducidos a HTTP en `error/` (`GlobalHandler`).
- Fechas solo en `America/Bogota` (RN-39) en JVM, Hibernate (`hibernate.jdbc.time_zone`) y Jackson (`spring.jackson.time-zone`); entidades usan `Instant`.
- **Una migración ya aplicada nunca se edita.** Todo cambio de esquema es una `V` nueva.

## Decisiones pendientes (docs/08)

D-1, D-4, D-5, D-6, D-8 y D-9 siguen pendientes. Si tu código toca una, marca `// PENDIENTE-DECISION-n` o pregunta. Al confirmarse pasan a `docs/02` como RN-xx y se borran de `docs/08`. D-2 → RN-47 y D-3 y D-7 → RN-46 ya están resueltas.

## Plan (docs/07 + docs/03)

Orden obligatorio. Al terminar cada fase: criterios de aceptación de `docs/07` + pruebas.

1. Fase 1 – Base: ✅ hecha.
2. Fase 2 – Catálogo: ✅ backend completo (frontend por separado RF-09/10/13).
3. Fase 3 – Inventario: ✅ implementado, incluidas las sesiones RN-46. Pendiente completar las pruebas de aceptación de la fase.
4. Fase 4 – Caja: ✅ implementado; pendiente RN-47 y pruebas de aceptación.
5. Fase 5 – Reportes: ✅ implementado; pendiente validar contra cálculo manual (docs/07).
6. Fase 6 (futura): facturación electrónica DIAN (fuera de v1).

## Pruebas

- Dos niveles (`docs/06`): `*Test` en `unitarias` y `arquitectura` (Surefire, sin Docker) y `*IT` en `integracion` (Failsafe, Testcontainers con PostgreSQL 16 real).
- Paquetes actuales: `unitarias`, `arquitectura` y el `@SpringBootTest` de contexto (requiere BD real arriba; migrar a `*IT`). Aún no existe `integracion` con Testcontainers.
- Registros críticos (IVA RN-11, costo promedio RN-23, consecutivo RN-31, descuentos D-1) requieren pruebas con tablas de casos, no solo caso feliz.
- Cada criterio de aceptación de `docs/07` debe tener una prueba `*IT` que lo respalde; el nombre de la prueba lleva el RN-xx.
- Concurrencia: N hilos vendiendo la última unidad, exactamente uno gana (RN-19); consecutivo sin saltos con rollback (RN-31).
