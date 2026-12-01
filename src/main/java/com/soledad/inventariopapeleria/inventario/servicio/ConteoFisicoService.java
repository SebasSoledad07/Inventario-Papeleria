package com.soledad.inventariopapeleria.inventario.servicio;

import com.soledad.inventariopapeleria.auditoria.servicio.AuditoriaService;
import com.soledad.inventariopapeleria.error.ErrorNegocio;
import com.soledad.inventariopapeleria.error.RecursoNoEncontrado;
import com.soledad.inventariopapeleria.inventario.api.ConteoDetalleDto;
import com.soledad.inventariopapeleria.inventario.api.ConteoFisicoResultado;
import com.soledad.inventariopapeleria.inventario.api.ConteoSesionDto;
import com.soledad.inventariopapeleria.inventario.dominio.ConteoDetalle;
import com.soledad.inventariopapeleria.inventario.dominio.ConteoSesion;
import com.soledad.inventariopapeleria.inventario.dominio.EstadoConteo;
import com.soledad.inventariopapeleria.inventario.repositorio.ConteoDetalleRepository;
import com.soledad.inventariopapeleria.inventario.repositorio.ConteoSesionRepository;
import com.soledad.inventariopapeleria.inventario.repositorio.StockRepository;
import com.soledad.inventariopapeleria.producto.dominio.Unidad;
import com.soledad.inventariopapeleria.producto.repositorio.ProductoRepository;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Coordina las sesiones persistentes de conteo físico y sus ajustes (RF-18, RN-46). */
@Service
public class ConteoFisicoService {

    private static final String MOTIVO = "conteo físico";

    private final ConteoSesionRepository sesiones;
    private final ConteoDetalleRepository detalles;
    private final ProductoRepository productos;
    private final StockRepository stock;
    private final InventarioService inventario;
    private final AuditoriaService auditoria;

    public ConteoFisicoService(ConteoSesionRepository sesiones, ConteoDetalleRepository detalles,
                               ProductoRepository productos, StockRepository stock,
                               InventarioService inventario, AuditoriaService auditoria) {
        this.sesiones = sesiones;
        this.detalles = detalles;
        this.productos = productos;
        this.stock = stock;
        this.inventario = inventario;
        this.auditoria = auditoria;
    }

    /** Abre el conteo si no hay una sesión abierta. */
    @Transactional
    public ConteoSesionDto abrir(Long usuarioId) {
        if (sesiones.abrir(usuarioId, Instant.now()) == 0) {
            throw new ErrorNegocio("Ya existe una sesión de conteo físico abierta.", "CONTEO_YA_ABIERTO");
        }
        return aDto(buscarAbierta());
    }

    /** Recupera la sesión abierta y la vista previa de sus ajustes. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConteoSesionDto consultarAbierta() {
        return aDto(buscarAbierta());
    }

    /** Recupera una sesión por id, incluso después de cerrarla. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ConteoSesionDto consultar(Long sesionId) {
        return aDto(sesiones.findById(sesionId).orElseThrow(() -> sesionInexistente(sesionId)));
    }

    /** Registra una observación con el saldo del producto disponible al capturar. */
    @Transactional
    public ConteoDetalleDto registrar(Long sesionId, Long productoId, int cantidad) {
        bloquearAbierta(sesionId);
        if (cantidad < 0) {
            throw new ErrorNegocio("La cantidad contada no puede ser negativa.");
        }
        var producto = productos.findById(productoId)
                .orElseThrow(() -> new RecursoNoEncontrado("No existe el producto con id " + productoId + "."));
        if (producto.getUnidad() == Unidad.SERVICIO) {
            throw new ErrorNegocio("Los servicios no manejan stock.");
        }
        var detalle = detalles.findBySesionIdAndProductoId(sesionId, productoId)
                .orElseGet(() -> new ConteoDetalle(sesionId, productoId));
        detalle.capturar(cantidad, producto.getStock(), Instant.now());
        return aDto(detalles.save(detalle));
    }

    /** Aplica las diferencias de las capturas al saldo vigente en una sola transacción. */
    @Transactional
    public ConteoFisicoResultado aplicar(Long sesionId, Long usuarioId) {
        var sesion = bloquearAbierta(sesionId);
        var capturas = detalles.findAllBySesionIdOrderByProductoId(sesionId);
        if (capturas.isEmpty()) {
            throw new ErrorNegocio("El conteo debe traer al menos un producto.");
        }
        var ajustes = capturas.stream().filter(detalle -> detalle.diferencia() != 0).toList();
        reservarSaldos(ajustes);
        for (ConteoDetalle detalle : ajustes) {
            int diferencia = detalle.diferencia();
            if (diferencia > 0) {
                inventario.ajustarPositivo(detalle.getProductoId(), diferencia, MOTIVO, usuarioId);
            } else {
                inventario.ajustarNegativo(detalle.getProductoId(), -diferencia, MOTIVO, usuarioId);
            }
        }
        sesion.aplicar(usuarioId, Instant.now());
        auditoria.registrar(usuarioId, "CONTEO_FISICO",
                "Sesión " + sesionId + ", " + ajustes.size() + " ajuste(s) aplicado(s)");
        return new ConteoFisicoResultado(ajustes.size());
    }

    /** Cierra una sesión abierta y conserva el historial de sus capturas. */
    @Transactional
    public ConteoSesionDto cancelar(Long sesionId, Long usuarioId) {
        var sesion = bloquearAbierta(sesionId);
        sesion.cancelar(Instant.now());
        auditoria.registrar(usuarioId, "CANCELAR_CONTEO_FISICO", "Sesión " + sesionId);
        return aDto(sesion);
    }

    private void reservarSaldos(List<ConteoDetalle> ajustes) {
        if (ajustes.isEmpty()) {
            return;
        }
        try {
            stock.bloquearSinEsperar(ajustes.stream().map(ConteoDetalle::getProductoId).toList());
        } catch (PessimisticLockingFailureException ex) {
            throw new ErrorNegocio("Hay un movimiento de inventario en curso. Vuelva a aplicar el conteo.", ex);
        }
    }

    private ConteoSesion buscarAbierta() {
        return sesiones.findByEstado(EstadoConteo.ABIERTA)
                .orElseThrow(() -> new RecursoNoEncontrado("No hay una sesión de conteo físico abierta."));
    }

    private ConteoSesion bloquearAbierta(Long id) {
        var sesion = sesiones.bloquearPorId(id).orElseThrow(() -> sesionInexistente(id));
        if (sesion.getEstado() != EstadoConteo.ABIERTA) {
            throw new ErrorNegocio("Solo se puede modificar una sesión de conteo abierta.", "CONTEO_CERRADO");
        }
        return sesion;
    }

    private static RecursoNoEncontrado sesionInexistente(Long id) {
        return new RecursoNoEncontrado("No existe la sesión de conteo con id " + id + ".");
    }

    private ConteoSesionDto aDto(ConteoSesion sesion) {
        return new ConteoSesionDto(sesion.getId(), sesion.getEstado().name(), sesion.getCreadoPor(),
                sesion.getCreadoEn(), sesion.getCerradoEn(), sesion.getAplicadoPor(),
                detalles.findAllBySesionIdOrderByProductoId(sesion.getId()).stream()
                        .map(ConteoFisicoService::aDto).toList());
    }

    private static ConteoDetalleDto aDto(ConteoDetalle detalle) {
        return new ConteoDetalleDto(detalle.getProductoId(), detalle.getCantidadContada(), detalle.getStockAlContar(),
                detalle.diferencia(), detalle.getContadoEn());
    }
}
