package com.soledad.inventariopapeleria.unitarias.venta;

import static org.assertj.core.api.Assertions.assertThat;

import com.soledad.inventariopapeleria.venta.servicio.CalculadoraVenta;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * RN-11: precio con IVA incluido, base e IVA redondeados al peso.
 */
class CalculadoraVentaTest {

    @ParameterizedTest(name = "{0} COP al {1}% → base {2}, IVA {3}")
    @CsvSource({
            "11900, 19, 10000, 1900",
            "1000, 19, 840, 160",
            "1001, 19, 841, 160",
            "10500, 5, 10000, 500",
            "10, 5, 10, 0",
            "11, 5, 10, 1",
            "12500, 0, 12500, 0",
            "0, 19, 0, 0"
    })
    void desglosaIvaIncluidoYRedondeaAlPeso_RN11(BigDecimal precio, BigDecimal tarifa,
                                               BigDecimal baseEsperada, BigDecimal ivaEsperado) {
        var desglose = CalculadoraVenta.calcularIvaIncluido(precio, tarifa);
        assertThat(desglose.base()).isEqualByComparingTo(baseEsperada);
        assertThat(desglose.iva()).isEqualByComparingTo(ivaEsperado);
        assertThat(desglose.base().add(desglose.iva())).isEqualByComparingTo(precio);
        assertThat(desglose.base().scale()).isZero();
        assertThat(desglose.iva().scale()).isZero();
    }
}
