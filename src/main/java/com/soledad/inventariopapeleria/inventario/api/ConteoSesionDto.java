package com.soledad.inventariopapeleria.inventario.api;

import java.time.Instant;
import java.util.List;

/** Estado y capturas persistidas de una sesión, incluidos sus ajustes previstos (RN-46). */
public record ConteoSesionDto(Long id, String estado, Long creadoPor, Instant creadoEn, Instant cerradoEn,
                              Long aplicadoPor, List<ConteoDetalleDto> detalles) {
}
