package com.soledad.inventariopapeleria.inventario.servicio;

import com.soledad.inventariopapeleria.producto.dominio.ProductoCreado;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Registra el saldo inicial en la transacción que crea el producto (RN-20). */
@Component
public class StockInicialListener {

    private final InventarioService inventario;

    public StockInicialListener(InventarioService inventario) {
        this.inventario = inventario;
    }

    /** Atiende el evento de alta de forma síncrona. */
    @EventListener
    public void alCrearProducto(ProductoCreado evento) {
        inventario.registrarStockInicial(evento.productoId(), evento.stockInicial(), evento.usuarioId());
    }
}
