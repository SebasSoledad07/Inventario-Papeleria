package com.soledad.inventariopapeleria.inventario.api;

import com.soledad.inventariopapeleria.inventario.servicio.ConteoFisicoService;
import com.soledad.inventariopapeleria.usuario.seguridad.UsuarioDatos;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API para abrir, retomar y cerrar sesiones de conteo físico (RF-18, RN-46). */
@RestController
@RequestMapping("/api/inventario/conteo-fisico/sesiones")
public class ConteoFisicoController {

    private final ConteoFisicoService servicio;

    public ConteoFisicoController(ConteoFisicoService servicio) {
        this.servicio = servicio;
    }

    /** Abre una sesión de conteo. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConteoSesionDto abrir(@AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.abrir(actor.getId());
    }

    /** Recupera la sesión abierta para continuar desde cualquier dispositivo. */
    @GetMapping("/abierta")
    public ConteoSesionDto abierta() {
        return servicio.consultarAbierta();
    }

    /** Consulta una sesión y la vista previa de sus diferencias. */
    @GetMapping("/{id}")
    public ConteoSesionDto consultar(@PathVariable Long id) {
        return servicio.consultar(id);
    }

    /** Registra una nueva observación física de un producto. */
    @PostMapping("/{id}/productos/{productoId}")
    public ConteoDetalleDto registrar(@PathVariable Long id, @PathVariable Long productoId,
                                      @Valid @RequestBody ConteoCapturaRequest captura) {
        return servicio.registrar(id, productoId, captura.cantidadContada());
    }

    /** Confirma los ajustes calculados y cierra la sesión. */
    @PostMapping("/{id}/aplicar")
    public ConteoFisicoResultado aplicar(@PathVariable Long id, @AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.aplicar(id, actor.getId());
    }

    /** Cancela el conteo y conserva sus capturas para consulta. */
    @PostMapping("/{id}/cancelar")
    public ConteoSesionDto cancelar(@PathVariable Long id, @AuthenticationPrincipal UsuarioDatos actor) {
        return servicio.cancelar(id, actor.getId());
    }
}
