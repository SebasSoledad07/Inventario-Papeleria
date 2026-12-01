package com.soledad.inventariopapeleria.producto.api;

import com.soledad.inventariopapeleria.producto.servicio.ProductoService;
import com.soledad.inventariopapeleria.usuario.dominio.Rol;
import com.soledad.inventariopapeleria.usuario.seguridad.UsuarioDatos;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/producto")
public class ProductoController {

    private final ProductoService servicio;

    public ProductoController(ProductoService servicio) {
        this.servicio = servicio;
    }

    /** Registra el alta de catálogo y su saldo inicial (RN-20). */
    @PostMapping
    public ProductoDto crear(@Valid @RequestBody ProductoRequest solicitud, @AuthenticationPrincipal UsuarioDatos actor) {
        boolean esAdmin = actor.getRol() == Rol.ADMIN;
        return servicio.crear(solicitud, actor.getId(), esAdmin).visiblePara(esAdmin);
    }

    @GetMapping("/codigo/{codigo}")
    public ProductoDto porCodigo(@PathVariable String codigo, @AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.buscarPorCodigo(codigo).visiblePara(actor.getRol() == Rol.ADMIN);
    }

    @GetMapping("/buscar")
    public List<ProductoDto> buscar(@RequestParam String q, @AuthenticationPrincipal UsuarioDatos actor) {
        return visiblesPara(servicio.buscarPorNombre(q), actor);
    }

    @GetMapping
    public List<ProductoDto> listarActivos(@AuthenticationPrincipal UsuarioDatos actor) {
        return visiblesPara(servicio.listarActivos(), actor);
    }

    /** Permite al administrador localizar productos pendientes de precio o activación (RN-48). */
    @GetMapping("/inactivos")
    public List<ProductoDto> listarInactivos() {
        return servicio.listarInactivos();
    }

    @PutMapping("/{id}/precio")
    public ProductoDto actualizarPrecio(@PathVariable Long id, @RequestBody Map<String, BigDecimal> body,
                                        @AuthenticationPrincipal UsuarioDatos actor) {
        BigDecimal nuevo = body.get("precioVenta");
        return servicio.actualizarPrecio(id, nuevo, actor.getId());
    }

    @PutMapping("/{id}")
    public ProductoDto actualizar(@PathVariable Long id, @Valid @RequestBody ProductoRequest req,
                                  @AuthenticationPrincipal UsuarioDatos actor) {
        boolean esAdmin = actor.getRol() == Rol.ADMIN;
        return servicio.actualizar(id, req, actor.getId(), esAdmin).visiblePara(esAdmin);
    }

    /** Inactiva el producto conservando su historial (RN-17). */
    @PutMapping("/{id}/inactivar")
    public ProductoDto inactivar(@PathVariable Long id, @AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.inactivar(id, actor.getId()).visiblePara(actor.getRol() == Rol.ADMIN);
    }

    @PutMapping("/{id}/activar")
    public ProductoDto activar(@PathVariable Long id, @AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.activar(id, actor.getId()).visiblePara(actor.getRol() == Rol.ADMIN);
    }

    private List<ProductoDto> visiblesPara(List<ProductoDto> productos, UsuarioDatos actor) {
        boolean esAdmin = actor.getRol() == Rol.ADMIN;
        return productos.stream().map(producto -> producto.visiblePara(esAdmin)).toList();
    }
}
