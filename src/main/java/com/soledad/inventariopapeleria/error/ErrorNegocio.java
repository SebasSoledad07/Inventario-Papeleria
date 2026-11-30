package com.soledad.inventariopapeleria.error;

/**
 * Error de regla de negocio: se traduce a una respuesta 400 en el
 * {@link GlobalHandler}. Los mensajes van en espanol de Colombia (RNF-03).
 */
public class ErrorNegocio extends RuntimeException {

    private final String codigo;

    public ErrorNegocio(String mensaje) {
        super(mensaje);
        this.codigo = null;
    }

    public ErrorNegocio(String mensaje, Throwable causa) {
        super(mensaje, causa);
        this.codigo = null;
    }

    public ErrorNegocio(String mensaje, String codigo) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
