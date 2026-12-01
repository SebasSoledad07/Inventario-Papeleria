package com.soledad.inventariopapeleria.unitarias.inventario;

import static org.assertj.core.api.Assertions.assertThat;

import com.soledad.inventariopapeleria.inventario.servicio.CalculadoraCostoPromedio;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CalculadoraCostoPromedioTest {

    @ParameterizedTest(name = "{0} a {1} COP + {2} a {3} COP → {4} COP")
    @CsvSource({
            "10, 1000, 5, 1200, 1067",
            "2, 1000, 1, 1001, 1000",
            "1, 1001, 1, 1000, 1001",
            "5, 800, 0, 900, 800",
            "0, 500, 5, 900, 900",
            "3, 1000, 1, 0, 750"
    })
    void calculaElCostoPonderadoYRedondeaAlPeso_RN23(int stock, BigDecimal costoActual, int cantidad,
                                                    BigDecimal costoEntrada, BigDecimal esperado) {
        BigDecimal nuevo = CalculadoraCostoPromedio.calcular(stock, costoActual, cantidad, costoEntrada);
        assertThat(nuevo).isEqualByComparingTo(esperado);
        assertThat(nuevo.scale()).isZero();
    }
}
