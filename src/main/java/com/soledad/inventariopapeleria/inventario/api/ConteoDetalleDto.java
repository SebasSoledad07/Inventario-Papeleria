package com.soledad.inventariopapeleria.inventario.api;

import java.time.Instant;

/** Captura y ajuste previsto para un producto de la sesión (RN-46). */
public record ConteoDetalleDto(Long productoId, int cantidadContada, int stockAlContar,
                               int diferencia, Instant contadoEn) {
}
