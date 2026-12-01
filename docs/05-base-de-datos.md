# Base de datos

Motor: **PostgreSQL 16 o superior**. El esquema vive en migraciones Flyway, no en este documento:

| Archivo | Contenido |
|---|---|
| `src/main/resources/db/migration/V1__esquema_inicial.sql` | Tablas, índices, triggers, datos iniciales |
| `src/main/resources/db/migration/V2__vista_estado_stock.sql` | Vista `v_estado_stock` (RF-30 a RF-33) |
| `src/main/resources/db/migration/V3__precio_pendiente_producto_inactivo.sql` | Precio pendiente para productos inactivos y primer precio en el historial (RN-48, RN-07) |
| `V4__conteo_fisico_sesiones.sql` *(prevista, RN-46)* | Tablas `conteo_sesion` y `conteo_detalle` |
| [`consultas-sql.md`](consultas-sql.md) | Consultas de reportes y operaciones críticas |

**Una migración ya aplicada nunca se edita.** Cualquier cambio de esquema es una migración nueva (`V3__...`, `V4__...`) y se refleja en este documento. Esto se verifica en el CI.

## Diagrama entidad-relación

```mermaid
erDiagram
    USUARIOS ||--o{ CAJAS : abre
    USUARIOS ||--o{ VENTAS : registra
    USUARIOS ||--o{ MOVIMIENTOS_INVENTARIO : realiza
    USUARIOS ||--o{ CONTEO_SESION : inicia
    CATEGORIAS ||--o{ PRODUCTOS : agrupa
    PROVEEDORES ||--o{ PRODUCTOS : suministra
    PROVEEDORES ||--o{ COMPRAS : factura
    PRODUCTOS ||--o{ DETALLE_VENTA : aparece_en
    PRODUCTOS ||--o{ DETALLE_COMPRA : aparece_en
    PRODUCTOS ||--o{ MOVIMIENTOS_INVENTARIO : tiene
    PRODUCTOS ||--o{ HISTORIAL_PRECIOS : tiene
    PRODUCTOS ||--o{ CONTEO_DETALLE : se_cuenta_en
    CLIENTES ||--o{ VENTAS : compra
    CAJAS ||--o{ VENTAS : contiene
    VENTAS ||--|{ DETALLE_VENTA : tiene
    VENTAS ||--|{ PAGOS_VENTA : se_paga_con
    COMPRAS ||--|{ DETALLE_COMPRA : tiene
    CONTEO_SESION ||--|{ CONTEO_DETALLE : tiene
```

## Motor de base de datos: PostgreSQL

Se usa **PostgreSQL 16 o superior** por estas razones:

- **Migraciones seguras.** En PostgreSQL el DDL es transaccional: si una migración de Flyway falla a mitad, se revierte completa y la base nunca queda a medio migrar.
- **Integridad estricta.** Rechaza cualquier dato inválido en lugar de ajustarlo en silencio, algo importante cuando se maneja dinero e inventario.
- **Reportes.** Vistas, vistas materializadas, `FILTER` y funciones de ventana permiten escribir los reportes de stock y ventas directamente en SQL.
- **Búsqueda de productos.** Con las extensiones `unaccent` y `pg_trgm`, buscar "lapiz" encuentra "Lápiz" y "cuardeno" encuentra "Cuaderno".
- **Consecutivos sin saltos.** `UPDATE ... RETURNING` permite tomar el siguiente número de venta de forma atómica.

**Decisiones de diseño del esquema:**

- Los dineros son `NUMERIC(12,0)`: exactos y en pesos enteros (RN-02).
- Los valores fijos (roles, medios de pago, tarifas de IVA) se guardan como `VARCHAR` con `CHECK` en lugar de tipos `ENUM` nativos, porque así se mapean directamente con `@Enumerated(EnumType.STRING)` de JPA y agregar un valor nuevo es una migración simple.
- Las fechas son `TIMESTAMPTZ` y la aplicación trabaja en la zona `America/Bogota`. Las consultas que agrupan por día deben convertir con `AT TIME ZONE 'America/Bogota'`.
- PostgreSQL **no crea índices automáticamente sobre las llaves foráneas**, así que el script los crea explícitamente.
- El consecutivo de ventas **no usa una secuencia**, porque las secuencias dejan saltos cuando una transacción se revierte. Se usa la tabla `consecutivos` bloqueando la fila dentro de la transacción de la venta (RN-31).

## Vista de estado del stock

`v_estado_stock` calcula en un solo lugar el estado de cada producto (`AGOTADO`, `STOCK_BAJO`, `POR_AGOTARSE`, `NORMAL`), los días de inventario y la cantidad sugerida de compra. Lee sus parámetros de la tabla `configuracion`, por lo que cambiar un umbral no requiere tocar código. Cumple RN-25 a RN-28.

- La columna `ultima_venta` solo considera el periodo de cálculo. Para el reporte de agotados (RF-31), la última venta histórica se consulta aparte en `detalle_venta`.
- Si el catálogo crece mucho, se puede convertir en `MATERIALIZED VIEW` con `REFRESH MATERIALIZED VIEW` cada hora.

## Cambios respecto al borrador original

La primera versión del esquema se corrigió en dos puntos (ya incluidos en `V1`):

1. `ventas.descuento_autorizado_por`: registra qué administrador autorizó un descuento por encima del límite (RN-33).
2. Tabla `auditoria`: cubre RN-45 para acciones que no quedan en otra tabla (usuarios, configuración). Los cambios de precio, ajustes de inventario y anulaciones ya quedan en `historial_precios`, `movimientos_inventario` y `ventas`.

## Migraciones V3 y V4

### V3: precio pendiente (RN-48)

El precio de venta pasa a aceptar `NULL`, con una restricción que lo exige mayor que cero cuando el producto está activo:

- Quitar `NOT NULL` de la columna del precio de venta de `productos`.
- Agregar un `CHECK` que exige un precio explícitamente no nulo y positivo si el producto está activo.
- Permitir `NULL` en `historial_precios.precio_anterior` para registrar el primer precio.

### V4: conteo físico (RN-46)

| Tabla | Columnas principales |
|---|---|
| `conteo_sesion` | `id`, `estado` (`ABIERTA`, `APLICADA`, `CANCELADA`, con `CHECK`), `creado_por` → `usuarios`, `creado_en`, `cerrado_en`, `aplicado_por` |
| `conteo_detalle` | `id`, `sesion_id` → `conteo_sesion`, `producto_id` → `productos`, `cantidad_contada`, `stock_al_contar` (foto del stock del sistema, ver D-7), `contado_en`; único por `(sesion_id, producto_id)` |

- Un índice único parcial sobre `conteo_sesion` garantiza una sola sesión `ABIERTA` a la vez.
- `cantidad_contada` y `stock_al_contar` usan el mismo tipo que `productos.stock`.
- Índices explícitos sobre las llaves foráneas.

## Pendientes de modelo

Ver [08-decisiones-pendientes.md](08-decisiones-pendientes.md): D-7 (conteo con ventas durante la sesión) puede afectar las columnas de `conteo_detalle`.
