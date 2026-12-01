# Plan de desarrollo y criterios de aceptación

## Fases

| Fase | Contenido | Requerimientos |
|---|---|---|
| 1. Base | Seguridad, usuarios, configuración, Flyway, categorías y proveedores | RF-08, RF-43 a RF-46 |
| 2. Catálogo | Productos, escaneo, catálogo externo, etiquetas, historial de precios | RF-01 a RF-13 |
| 3. Inventario | Compras, ajustes, kárdex, conteo físico | RF-14 a RF-18 |
| 4. Caja | Apertura y cierre, ventas, pagos, tirilla, anulaciones | RF-19 a RF-29 |
| 5. Reportes | Stock bajo, agotados, por agotarse, pedidos, ventas, utilidad, exportación, panel | RF-30 a RF-42 |
| 6. Facturación (futura) | Integración con proveedor tecnológico para facturación electrónica o documento equivalente POS de la DIAN | Fuera de la versión 1 |

---

## Criterios de aceptación clave

Las pruebas de aceptación del backend están en `CajaVentasIT` y usan PostgreSQL 16 mediante Testcontainers.

| Criterio | Prueba de aceptación |
|---|---|
| Al escanear un producto registrado, su nombre y precio en COP aparecen en menos de un segundo. | `decodificaYEncuentraElProductoConNombreYPrecioEnMenosDeUnSegundo_RF06_RF11_RN01` mide la decodificación de la imagen y la búsqueda por código mediante MockMvc. Queda por medir de extremo a extremo con el lector y el frontend. |
| Una venta confirmada descuenta exactamente las unidades vendidas y deja un movimiento por producto en el kárdex. | `confirmaUnaSalidaPorProductoEIncluyeIvaRedondeadoPorLinea_RN11_RN37`, con dos productos y un producto repetido en dos líneas. |
| Ninguna operación permite que el stock quede negativo. | `dosCajerosCompitenPorLaUltimaUnidad_RN19_RN31_RN37`, `ventaQueDejaSaldoInsuficienteRevierteTodosLosAjustes_RN19_RN46` y `altaEnCeroNoGeneraMovimientoYRechazaExistenciasInvalidas_RN19_RN20_RN24`. |
| Una venta anulada devuelve las unidades al inventario y se excluye de los reportes de ventas. | `reportesDeVentaExcluyenLaAnulacionYElStockSeDevuelve_RN38` comprueba el saldo, ventas por periodo, pagos y productos más vendidos. |
| El reporte de stock bajo muestra todos y solo los productos activos con `stock ≤ stock_minimo`. | `stockBajoIncluyeSoloActivosEnElMinimoOInferior_RN25_RN26`, con mínimo propio y por defecto. |
| El reporte de productos por agotarse coincide con el cálculo manual de días de inventario para una muestra. | `porAgotarseCoincideConDiasDeInventarioCalculadosAMano_RN26_RN27`, con resultados de cuatro, cinco y siete días. |
| Los valores monetarios en pantalla, tirillas y exportaciones aparecen con el formato `$ 12.500`. | `tirillaYExportacionesPresentanImportesEnPesosColombianos_RN03` verifica la tirilla HTML y lee los archivos Excel y PDF generados. Queda por verificar la presentación en pantalla en el frontend. |
| El cuadre de caja calcula correctamente la diferencia entre el efectivo esperado y el contado. | `efectivoEsperadoExcluyeElPagoYElCambioDeLaVentaAnulada_RN41_RN47`, con un faltante de 100 pesos. |

`CalculadoraVentaTest` y `CalculadoraCostoPromedioTest` cubren tablas de casos para RN-11 y RN-23. `revierteLaVentaYReutilizaElSiguienteConsecutivo_RN31_RN37` comprueba el rollback y la continuidad del consecutivo con cero, dos y cinco ventas previas.

El frontend hermano tiene pruebas aisladas del formato de moneda y del campo del escáner. Para verificar el flujo real con el navegador y el lector, el cliente debe completar el intercambio de token CSRF establecido en RN-49.
