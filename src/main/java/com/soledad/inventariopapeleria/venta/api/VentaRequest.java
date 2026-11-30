package com.soledad.inventariopapeleria.venta.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

@JsonIgnoreProperties("descuentoAutorizadoPor") // RN-33: el ID recibido de clientes anteriores no autoriza.
public record VentaRequest(
        Long cajaId,
        Long clienteId,
        BigDecimal descuentoTotal,
        @Valid AutorizacionDescuentoRequest autorizacionDescuento,
        @NotEmpty(message = "La venta debe traer al menos un producto.")
        @Valid
        List<ItemVentaRequest> items,
        @NotEmpty(message = "La venta debe traer al menos un pago.")
        @Valid
        List<PagoRequest> pagos) {
}
