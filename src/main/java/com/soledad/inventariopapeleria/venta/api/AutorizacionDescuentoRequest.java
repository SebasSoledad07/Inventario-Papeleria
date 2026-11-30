package com.soledad.inventariopapeleria.venta.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Credenciales de autorización para un cobro por encima del límite (RN-33, D-6). */
public record AutorizacionDescuentoRequest(
        @NotBlank(message = "Escribe el usuario del administrador.") @Size(max = 60) String usuario,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @Schema(accessMode = Schema.AccessMode.WRITE_ONLY)
        @NotBlank(message = "Escribe la clave del administrador.") @Size(max = 100) String clave) {

    @Override
    public String toString() {
        return "AutorizacionDescuentoRequest[credenciales omitidas]";
    }
}
