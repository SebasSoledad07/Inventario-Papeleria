package com.soledad.inventariopapeleria.inventario.dominio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Sesión persistente de conteo físico, compartida por los operadores de inventario (RN-46). */
@Entity
@Table(name = "conteo_sesion")
public class ConteoSesion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private EstadoConteo estado;

    @Column(nullable = false, updatable = false)
    private Long creadoPor;

    @Column(nullable = false, updatable = false)
    private Instant creadoEn;

    private Instant cerradoEn;
    private Long aplicadoPor;

    protected ConteoSesion() {
    }

    /** Identificador de la sesión. */
    public Long getId() { return id; }

    /** Estado actual de la sesión. */
    public EstadoConteo getEstado() { return estado; }

    /** Usuario que abrió la sesión. */
    public Long getCreadoPor() { return creadoPor; }

    /** Fecha de apertura de la sesión. */
    public Instant getCreadoEn() { return creadoEn; }

    /** Fecha de aplicación o cancelación, si la sesión terminó. */
    public Instant getCerradoEn() { return cerradoEn; }

    /** Usuario que aplicó los ajustes, cuando corresponde. */
    public Long getAplicadoPor() { return aplicadoPor; }

    /** Marca la sesión como aplicada después de registrar los ajustes. */
    public void aplicar(Long usuarioId, Instant ahora) {
        estado = EstadoConteo.APLICADA;
        aplicadoPor = usuarioId;
        cerradoEn = ahora;
    }

    /** Cierra la sesión sin aplicar sus diferencias. */
    public void cancelar(Instant ahora) {
        estado = EstadoConteo.CANCELADA;
        cerradoEn = ahora;
    }
}
