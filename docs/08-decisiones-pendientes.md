# Decisiones pendientes

Vacíos que se detectaron al revisar el documento original. Cada uno trae una **propuesta**. Hasta que el dueño del proyecto las confirme, **el agente no debe inventar la regla**: debe preguntar o usar la propuesta marcándola con `// PENDIENTE-DECISION-n`.

Cuando una decisión se confirme, se convierte en una regla `RN-xx` en [02-reglas-de-negocio.md](02-reglas-de-negocio.md) y se borra de aquí. Los números D-n no se reutilizan.

**Ya resueltas:** D-2 → RN-47 (anulación solo con caja abierta), D-3 → RN-46 (conteo físico en el servidor). Al resolver D-2 se debe quitar el marcador `// PENDIENTE-DECISION-2` del código.

## D-1. Prorrateo del descuento sobre el total

**Problema.** RN-33 permite descuentos sobre el total de la venta, pero el IVA se calcula y se redondea por línea (RN-11) y `detalle_venta` guarda el descuento por línea.

**Propuesta.** El descuento global se reparte entre las líneas en proporción a su `total_linea`. La diferencia por redondeo se asigna a la última línea. Después se calcula base e IVA de cada línea sobre su valor ya descontado. La suma de las líneas debe coincidir exactamente con el total de la venta.

**Prueba obligatoria.** `CalculadoraVenta` con descuentos que no se dividen exactamente (por ejemplo, 3 líneas y un descuento de $1.000).

**Riesgo a revisar.** Un descuento autorizado dentro del límite puede dejar la venta por debajo del costo sin advertencia (RN-06 solo cubre el precio de lista).

## D-4. Administrador inicial

**Problema.** Sin un usuario no se puede iniciar sesión, y una contraseña fija dentro de una migración es un riesgo.

**Propuesta.** `AdminInicialRunner` (módulo `usuario`) se ejecuta al arrancar. Si la tabla `usuarios` está vacía, crea un `ADMIN` con el usuario y la clave de las variables `ADMIN_INICIAL_USUARIO` y `ADMIN_INICIAL_CLAVE`, cifrada con BCrypt (RN-43). Si la clave está vacía, no crea nada y escribe una advertencia en el log. Debe cambiarse en el primer inicio de sesión.

## D-5. Impresión de la tirilla

**Problema.** El documento exige impresora térmica de 58/80 mm (RF-26) pero no define cómo se imprime.

**Propuesta.** En la versión 1, una vista HTML con CSS `@page` (ancho 58 mm u 80 mm según configuración) impresa desde el navegador con el driver de la impresora. No se usa ESC/POS. Si el cajón monedero debe abrirse automáticamente, se evalúa en una versión posterior.

## D-6. Autorización de descuentos

**Problema.** RN-33 exige autorización de un administrador, pero no dice cómo se otorga durante la venta.

**Propuesta.** Si el descuento supera el límite, la caja pide usuario y clave de un `ADMIN` en una ventana emergente. El servicio valida las credenciales, y `ventas.descuento_autorizado_por` guarda ese usuario. La clave no se guarda ni se registra en ningún log.

**Riesgo a revisar.** Esa ventana valida credenciales de administrador desde la sesión de un cajero, así que es un punto de fuerza bruta. Conviene limitar los intentos fallidos por usuario y por sesión.

## D-7. Conteo físico con ventas durante la sesión

**Problema.** RN-46 permite sesiones de conteo que se pausan y retoman. Si se vende un producto después de contarlo y antes de aplicar la sesión, comparar lo contado contra el stock actual genera un ajuste falso.

**Propuesta.** Al registrar cada producto contado se guarda una foto del stock del sistema en ese momento (`stock_al_contar`). Al aplicar, la diferencia se calcula como `contado − (stock_actual − movimientos posteriores a la foto)`, es decir, se descuentan los movimientos que ocurrieron después del conteo de ese producto. Se muestra una vista previa de los ajustes antes de confirmar.

**Alternativa.** Bloquear las ventas mientras haya una sesión abierta. Es más simple pero detiene la caja.

## D-8. El bodeguero y los costos

**Problema.** RN-44 reserva los costos al administrador, pero RF-14 exige que quien registra una entrada de mercancía digite el costo unitario, y esa tarea corresponde al bodeguero.

**Propuesta.** El bodeguero puede **ingresar** el costo al registrar compras y productos, pero las respuestas de la API para su rol nunca devuelven costos, costo promedio ni utilidades (se verifica con una prueba de DTOs). Solo el administrador ve y edita costos ya guardados.

## D-9. Días de inventario cuando el producto estuvo agotado

**Problema.** RN-27 divide las unidades vendidas entre 30 días fijos. Si el producto estuvo agotado parte del periodo, el promedio sale bajo justo en los productos que más se agotan, y la alerta de "por agotarse" llega tarde.

**Propuesta.** Dividir solo entre los días del periodo en que hubo stock al inicio del día. Requiere reconstruir el stock diario desde el kárdex.

**Alternativa.** Dejar RN-27 como está y documentar la limitación.