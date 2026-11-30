package com.soledad.inventariopapeleria.inventario.api;

import com.soledad.inventariopapeleria.inventario.servicio.InventarioService;
import com.soledad.inventariopapeleria.producto.api.ProductoDto;
import com.soledad.inventariopapeleria.producto.api.ProductoRequest;
import com.soledad.inventariopapeleria.usuario.dominio.Rol;
import com.soledad.inventariopapeleria.usuario.seguridad.UsuarioDatos;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Alta de catálogo y entrada inicial de inventario (RN-20, RN-21). */
@RestController
public class AltaProductoController {

    private final InventarioService inventario;

    public AltaProductoController(InventarioService inventario) {
        this.inventario = inventario;
    }

    @PostMapping("/api/producto")
    public ProductoDto crear(@Valid @RequestBody ProductoRequest solicitud, @AuthenticationPrincipal UsuarioDatos actor) {
        boolean esAdmin = actor.getRol() == Rol.ADMIN;
        return inventario.darDeAltaProducto(solicitud, actor.getId(), esAdmin).visiblePara(esAdmin);
    }
}
