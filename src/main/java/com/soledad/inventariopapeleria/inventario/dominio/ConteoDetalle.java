package com.soledad.inventariopapeleria.inventario.dominio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Última captura de un producto y su saldo de referencia dentro de una sesión (RN-46). */
@Entity
@Table(name = "conteo_detalle")
public class ConteoDetalle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long sesionId;

    @Column(nullable = false, updatable = false)
    private Long productoId;

    @Column(nullable = false)
    private int cantidadContada;

    @Column(nullable = false)
    private int stockAlContar;

    @Column(nullable = false)
    private Instant contadoEn;

    protected ConteoDetalle() {
    }

    /** Prepara un detalle para la primera captura de un producto en la sesión. */
    public ConteoDetalle(Long sesionId, Long productoId) {
        this.sesionId = sesionId;
        this.productoId = productoId;
    }

    /** Registra juntos el conteo y el saldo de referencia de la nueva captura. */
    public void capturar(int cantidad, int stock, Instant ahora) {
        cantidadContada = cantidad;
        stockAlContar = stock;
        contadoEn = ahora;
    }

    /** Identificador del producto contado. */
    public Long getProductoId() { return productoId; }

    /** Cantidad observada en el conteo. */
    public int getCantidadContada() { return cantidadContada; }

    /** Saldo de inventario al registrar la captura. */
    public int getStockAlContar() { return stockAlContar; }

    /** Fecha de la última captura del producto. */
    public Instant getContadoEn() { return contadoEn; }

    /** Ajuste necesario a partir del saldo capturado, independientemente de movimientos posteriores. */
    public int diferencia() { return cantidadContada - stockAlContar; }
}
