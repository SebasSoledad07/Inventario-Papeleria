package com.soledad.inventariopapeleria.reporte.exportacion;

import com.soledad.inventariopapeleria.compartido.Pesos;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Set;

/** Formato compartido por los archivos Excel y PDF (RN-03). */
final class FormatoExportacion {

    private static final Set<String> COLUMNAS_MONETARIAS = Set.of(
            "costo", "valor", "valor_inmovilizado", "costo_estimado_cop", "total_proveedor_cop",
            "base_efectivo", "efectivo_contado", "diferencia");

    private FormatoExportacion() {
    }

    static String valor(String columna, Object dato) {
        if (dato instanceof BigDecimal monto && COLUMNAS_MONETARIAS.contains(columna)) {
            return Pesos.formatear(monto);
        }
        return Objects.toString(dato, "");
    }
}
