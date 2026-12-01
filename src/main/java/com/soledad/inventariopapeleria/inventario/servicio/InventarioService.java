package com.soledad.inventariopapeleria.inventario.servicio;

import com.soledad.inventariopapeleria.auditoria.servicio.AuditoriaService;
import com.soledad.inventariopapeleria.error.ErrorNegocio;
import com.soledad.inventariopapeleria.error.RecursoNoEncontrado;
import com.soledad.inventariopapeleria.inventario.api.MovimientoDto;
import com.soledad.inventariopapeleria.inventario.dominio.MovimientoInventario;
import com.soledad.inventariopapeleria.inventario.dominio.TipoMovimiento;
import com.soledad.inventariopapeleria.inventario.repositorio.MovimientoInventarioRepository;
import com.soledad.inventariopapeleria.inventario.repositorio.StockRepository;
import com.soledad.inventariopapeleria.producto.dominio.Producto;
import com.soledad.inventariopapeleria.producto.dominio.Unidad;
import com.soledad.inventariopapeleria.producto.repositorio.ProductoRepository;
import com.soledad.inventariopapeleria.usuario.dominio.Usuario;
import com.soledad.inventariopapeleria.usuario.repositorio.UsuarioRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Unica puerta para cambiar stock (RN-20). Todo cambio genera kardex.
 * El descuento usa una actualización condicionada al saldo disponible (RN-19).
 */
@Service
public class InventarioService {

    private final StockRepository stockRepository;
    private final ProductoRepository productoRepository;
    private final MovimientoInventarioRepository movimientoRepository;
    private final UsuarioRepository usuarioRepository;
    private final AuditoriaService auditoria;
    private final EntityManager entidades;

    public InventarioService(StockRepository stockRepository,
                             ProductoRepository productoRepository,
                             MovimientoInventarioRepository movimientoRepository,
                             UsuarioRepository usuarioRepository,
                             AuditoriaService auditoria,
                             EntityManager entidades) {
        this.stockRepository = stockRepository;
        this.productoRepository = productoRepository;
        this.movimientoRepository = movimientoRepository;
        this.usuarioRepository = usuarioRepository;
        this.auditoria = auditoria;
        this.entidades = entidades;
    }

    /** Registra el saldo inicial dentro de la transacción del alta (RN-20, RN-21). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarStockInicial(Long productoId, int cantidad, Long usuarioId) {
        if (cantidad < 0) {
            throw new ErrorNegocio("El stock inicial no puede ser negativo.");
        }
        if (cantidad == 0) {
            return;
        }
        Producto producto = buscarProducto(productoId);
        if (producto.getUnidad() == Unidad.SERVICIO) {
            throw new ErrorNegocio("Los servicios no manejan stock."); // RN-24
        }
        incrementarYActualizarSaldo(productoId, cantidad);
        registrarMovimiento(producto, TipoMovimiento.STOCK_INICIAL, cantidad,
                "Alta de producto " + producto.getCodigoBarras(), null, usuarioId);
    }

    /** Aplica una línea de compra con el producto bloqueado en la transacción de la compra (RN-20, RN-23). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarEntradaCompra(Producto producto, int cantidad, BigDecimal costoUnitario, String referencia,
                                       Long usuarioId) {
        BigDecimal costoPromedio = CalculadoraCostoPromedio.calcular(
                producto.getStock(), producto.getCosto(), cantidad, costoUnitario);
        incrementarYActualizarSaldo(producto.getId(), cantidad);
        producto.setCosto(costoPromedio);
        producto.setActualizadoEn(Instant.now());
        registrarMovimiento(producto, TipoMovimiento.ENTRADA_COMPRA, cantidad, referencia, null, usuarioId);
    }

    @Transactional
    public void descontar(Long productoId, int cantidad, String referencia, Long usuarioId) {
        if (cantidad <= 0) {
            throw new ErrorNegocio("La cantidad a descontar debe ser mayor a cero.");
        }
        int filas = stockRepository.descontarStock(productoId, cantidad);
        Producto actualizado = recargarProducto(productoId);
        if (filas == 0) {
            throw new ErrorNegocio("Stock insuficiente para el producto '" + actualizado.getNombre()
                    + "'. Disponible: " + actualizado.getStock() + ", solicitado: " + cantidad + ".");
        }
        registrarMovimiento(actualizado, TipoMovimiento.SALIDA_VENTA, cantidad, referencia, null, usuarioId);
        auditoria.registrar(usuarioId, "DESCONTAR_STOCK", "Producto id " + productoId + ", cant " + cantidad);
    }

    @Transactional
    public void devolver(Long productoId, int cantidad, String referencia, Long usuarioId) {
        if (cantidad <= 0) {
            throw new ErrorNegocio("La cantidad a devolver debe ser mayor a cero.");
        }
        Producto actualizado = incrementarYActualizarSaldo(productoId, cantidad);
        registrarMovimiento(actualizado, TipoMovimiento.DEVOLUCION_VENTA, cantidad, referencia, null, usuarioId);
        auditoria.registrar(usuarioId, "DEVOLVER_STOCK", "Producto id " + productoId + ", cant " + cantidad);
    }

    @Transactional
    public void ajustarPositivo(Long productoId, int cantidad, String motivo, Long usuarioId) {
        if (cantidad <= 0) {
            throw new ErrorNegocio("La cantidad debe ser mayor a cero.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw new ErrorNegocio("El motivo es obligatorio para el ajuste de inventario.");
        }
        Producto actualizado = incrementarYActualizarSaldo(productoId, cantidad);
        registrarMovimiento(actualizado, TipoMovimiento.AJUSTE_POSITIVO, cantidad, null, motivo, usuarioId);
        auditoria.registrar(usuarioId, "AJUSTE_POSITIVO", "Producto id " + productoId + ", cant " + cantidad + ", motivo: " + motivo);
    }

    @Transactional
    public void ajustarNegativo(Long productoId, int cantidad, String motivo, Long usuarioId) {
        if (cantidad <= 0) {
            throw new ErrorNegocio("La cantidad debe ser mayor a cero.");
        }
        if (motivo == null || motivo.isBlank()) {
            throw new ErrorNegocio("El motivo es obligatorio para el ajuste de inventario.");
        }
        int filas = stockRepository.descontarStock(productoId, cantidad);
        Producto actualizado = recargarProducto(productoId);
        if (filas == 0) {
            throw new ErrorNegocio("Stock insuficiente para el ajuste. Disponible: " + actualizado.getStock() + ".");
        }
        registrarMovimiento(actualizado, TipoMovimiento.AJUSTE_NEGATIVO, cantidad, null, motivo, usuarioId);
        auditoria.registrar(usuarioId, "AJUSTE_NEGATIVO", "Producto id " + productoId + ", cant " + cantidad + ", motivo: " + motivo);
    }

    /** Kardex de un producto (RF-17): todos sus movimientos, del mas antiguo al mas reciente. */
    @Transactional(readOnly = true)
    public List<MovimientoDto> consultarKardex(Long productoId) {
        buscarProducto(productoId);
        List<MovimientoInventario> movimientos = movimientoRepository.findByProductoIdOrderByFechaAsc(productoId);
        Map<Long, String> nombres = nombresUsuarios(movimientos);
        return movimientos.stream()
                .map(movimiento -> MovimientoDto.desde(movimiento, nombres.get(movimiento.getUsuarioId())))
                .toList();
    }

    private Producto incrementarYActualizarSaldo(Long productoId, int cantidad) {
        if (stockRepository.incrementarStock(productoId, cantidad) == 0) {
            throw new RecursoNoEncontrado("No existe el producto con id " + productoId + ".");
        }
        return recargarProducto(productoId);
    }

    private Producto buscarProducto(Long productoId) {
        return productoRepository.findById(productoId)
                .orElseThrow(() -> new RecursoNoEncontrado("No existe el producto con id " + productoId + "."));
    }

    private Producto recargarProducto(Long productoId) {
        Producto producto = buscarProducto(productoId);
        // El SQL de stock no actualiza la entidad que ya está en el contexto de persistencia.
        entidades.refresh(producto);
        return producto;
    }

    private Map<Long, String> nombresUsuarios(List<MovimientoInventario> movimientos) {
        List<Long> ids = movimientos.stream().map(MovimientoInventario::getUsuarioId).distinct().toList();
        return usuarioRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Usuario::getId, Usuario::getNombre));
    }

    private void registrarMovimiento(Producto producto, TipoMovimiento tipo, int cantidad, String referencia, String motivo, Long usuarioId) {
        MovimientoInventario m = new MovimientoInventario();
        m.setProducto(producto);
        m.setTipo(tipo);
        m.setCantidad(cantidad);
        m.setStockResultante(producto.getStock());
        m.setReferencia(referencia);
        m.setMotivo(motivo);
        m.setUsuarioId(usuarioId);
        m.setFecha(Instant.now());
        movimientoRepository.save(m);
    }
}
