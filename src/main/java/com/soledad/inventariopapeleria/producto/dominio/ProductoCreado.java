package com.soledad.inventariopapeleria.producto.dominio;

/**
 * Alta de un producto con el saldo solicitado para su entrada inicial (RN-20).
 *
 * @param productoId identificador del producto creado
 * @param stockInicial cantidad solicitada para el saldo inicial
 * @param usuarioId identificador del usuario que realizó el alta
 */
public record ProductoCreado(Long productoId, int stockInicial, Long usuarioId) {
}
