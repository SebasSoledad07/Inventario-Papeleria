package com.soledad.inventariopapeleria.compartido;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Utilidades de dinero. El dinero se maneja en pesos enteros (RN-02),
 * nunca con double ni float.
 */
public final class Pesos {

    private static final ThreadLocal<NumberFormat> FORMATO_COP = ThreadLocal.withInitial(() -> {
        NumberFormat formato = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("es-CO"));
        formato.setMaximumFractionDigits(0);
        return formato;
    });

    private Pesos() {
    }

    /** Redondea al peso mas cercano (RN-02). */
    public static BigDecimal redondear(BigDecimal valor) {
        return valor.setScale(0, RoundingMode.HALF_UP);
    }

    /** Formato colombiano, ej. $ 4.500 (RN-03). */
    public static String formatear(BigDecimal valor) {
        return FORMATO_COP.get().format(valor).replace('\u00a0', ' ');
    }

    /** Formato colombiano a partir del valor redondeado (RN-03). */
    public static String formatear(long valor) {
        return formatear(BigDecimal.valueOf(valor));
    }

}
