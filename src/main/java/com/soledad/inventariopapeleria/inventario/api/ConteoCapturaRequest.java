package com.soledad.inventariopapeleria.inventario.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Cantidad física observada para un producto (RN-46).
 *
 * @param cantidadContada unidades observadas en esta captura
 */
public record ConteoCapturaRequest(@NotNull @PositiveOrZero Integer cantidadContada) {
}
