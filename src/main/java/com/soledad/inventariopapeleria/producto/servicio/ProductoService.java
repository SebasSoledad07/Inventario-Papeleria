package com.soledad.inventariopapeleria.producto.servicio;

import com.soledad.inventariopapeleria.auditoria.servicio.AuditoriaService;
import com.soledad.inventariopapeleria.codigo.GeneradorCodigoInterno;
import com.soledad.inventariopapeleria.codigo.NormalizadorCodigo;
import com.soledad.inventariopapeleria.error.ErrorNegocio;
import com.soledad.inventariopapeleria.error.RecursoNoEncontrado;
import com.soledad.inventariopapeleria.producto.api.ProductoDto;
import com.soledad.inventariopapeleria.producto.api.ProductoRequest;
import com.soledad.inventariopapeleria.producto.dominio.HistorialPrecios;
import com.soledad.inventariopapeleria.producto.dominio.Producto;
import com.soledad.inventariopapeleria.producto.dominio.ProductoCreado;
import com.soledad.inventariopapeleria.producto.dominio.TarifaIva;
import com.soledad.inventariopapeleria.producto.dominio.Unidad;
import com.soledad.inventariopapeleria.producto.repositorio.CategoriaRepository;
import com.soledad.inventariopapeleria.producto.repositorio.HistorialPreciosRepository;
import com.soledad.inventariopapeleria.producto.repositorio.ProductoRepository;
import com.soledad.inventariopapeleria.proveedor.repositorio.ProveedorRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductoService {

    private final ProductoRepository productoRepository;
    private final CategoriaRepository categoriaRepository;
    private final ProveedorRepository proveedorRepository;
    private final HistorialPreciosRepository historialRepository;
    private final AuditoriaService auditoria;
    private final ApplicationEventPublisher eventos;

    public ProductoService(ProductoRepository productoRepository,
                           CategoriaRepository categoriaRepository,
                           ProveedorRepository proveedorRepository,
                           HistorialPreciosRepository historialRepository,
                           AuditoriaService auditoria,
                           ApplicationEventPublisher eventos) {
        this.productoRepository = productoRepository;
        this.categoriaRepository = categoriaRepository;
        this.proveedorRepository = proveedorRepository;
        this.historialRepository = historialRepository;
        this.auditoria = auditoria;
        this.eventos = eventos;
    }

    /** Crea el producto y publica su alta en la misma transacción (RN-20). */
    @Transactional
    public ProductoDto crear(ProductoRequest req, Long actorId, boolean esAdmin) {
        validarPrecio(req.precioVenta());
        String codigo = resolverCodigo(req.codigoBarras());
        if (productoRepository.existsByCodigoBarras(codigo)) {
            throw new ErrorNegocio("Ya existe un producto con el codigo de barras '" + codigo + "'.");
        }
        Producto p = new Producto();
        p.setCodigoBarras(codigo);
        p.setNombre(req.nombre().trim());
        p.setMarca(req.marca() != null ? req.marca().trim() : null);
        p.setCategoria(categoriaRepository.findById(req.categoriaId())
                .orElseThrow(() -> new RecursoNoEncontrado("No existe la categoria con id " + req.categoriaId() + ".")));
        if (req.proveedorId() != null) {
            p.setProveedor(proveedorRepository.findById(req.proveedorId())
                    .orElseThrow(() -> new RecursoNoEncontrado("No existe el proveedor con id " + req.proveedorId() + ".")));
        }
        p.setUnidad(Unidad.valueOf(req.unidad().trim().toUpperCase()));
        p.setTarifaIva(TarifaIva.desde(req.tarifaIva()));
        p.setPrecioVenta(req.precioVenta());
        p.setCosto(esAdmin && req.costo() != null ? req.costo() : BigDecimal.ZERO);
        p.setStockMinimo(req.stockMinimo());
        p.setActivo(true);
        Instant ahora = Instant.now();
        p.setCreadoEn(ahora);
        p.setActualizadoEn(ahora);
        Producto guardado = productoRepository.save(p);
        auditoria.registrar(actorId, "CREAR_PRODUCTO", "Producto: " + guardado.getCodigoBarras());
        int inicial = req.stockInicial() == null ? 0 : req.stockInicial();
        eventos.publishEvent(new ProductoCreado(guardado.getId(), inicial, actorId));
        return ProductoDto.desde(guardado);
    }

    @Transactional(readOnly = true)
    public ProductoDto buscarPorCodigo(String codigo) {
        String c = NormalizadorCodigo.normalizar(codigo);
        return productoRepository.findByCodigoBarras(c).map(ProductoDto::desde)
                .orElseThrow(() -> new RecursoNoEncontrado("No existe un producto con el codigo '" + c + "'."));
    }

    @Transactional(readOnly = true)
    public List<ProductoDto> buscarPorNombre(String texto) {
        return productoRepository.buscarPorNombreSimilar(texto).stream().map(ProductoDto::desde).toList();
    }

    @Transactional(readOnly = true)
    public List<ProductoDto> listarActivos() {
        return productoRepository.findAllByActivoTrueOrderByNombreAsc().stream().map(ProductoDto::desde).toList();
    }

    /**
     * Edita todos los datos del producto y, si cambia, su precio con historial
     * (RF-05, RN-07). El stock no se toca aqui: solo lo modifica inventario
     * (RN-20).
     */
    @Transactional
    public ProductoDto actualizar(Long id, ProductoRequest req, Long actorId, boolean esAdmin) {
        Producto p = buscar(id);
        // RN-44: en una edición general, un precio enviado por bodega debe coincidir con el vigente.
        if (!esAdmin && req.precioVenta() != null && req.precioVenta().compareTo(p.getPrecioVenta()) != 0) {
            throw new AccessDeniedException("Solo un administrador puede cambiar el precio.");
        }
        p.setCodigoBarras(resolverCodigoEdicion(req.codigoBarras(), p));
        p.setNombre(req.nombre().trim());
        p.setMarca(req.marca() != null ? req.marca().trim() : null);
        p.setCategoria(categoriaRepository.findById(req.categoriaId())
                .orElseThrow(() -> new RecursoNoEncontrado("No existe la categoria con id " + req.categoriaId() + ".")));
        p.setProveedor(null);
        if (req.proveedorId() != null) {
            p.setProveedor(proveedorRepository.findById(req.proveedorId())
                    .orElseThrow(() -> new RecursoNoEncontrado("No existe el proveedor con id " + req.proveedorId() + ".")));
        }
        p.setUnidad(Unidad.valueOf(req.unidad().trim().toUpperCase()));
        p.setTarifaIva(TarifaIva.desde(req.tarifaIva()));
        if (esAdmin && req.precioVenta() != null) {
            aplicarCambioPrecio(p, req.precioVenta(), actorId);
        }
        if (esAdmin && req.costo() != null) {
            p.setCosto(req.costo());
        }
        p.setStockMinimo(req.stockMinimo());
        p.setActualizadoEn(Instant.now());
        Producto guardado = productoRepository.save(p);
        auditoria.registrar(actorId, "EDITAR_PRODUCTO", "Producto id " + id);
        return ProductoDto.desde(guardado);
    }

    @Transactional
    public ProductoDto actualizarPrecio(Long id, BigDecimal nuevoPrecio, Long actorId) {
        validarPrecio(nuevoPrecio);
        Producto p = buscar(id);
        aplicarCambioPrecio(p, nuevoPrecio, actorId);
        return ProductoDto.desde(p);
    }

    private void validarPrecio(BigDecimal precio) {
        if (precio == null || precio.signum() <= 0) {
            throw new ErrorNegocio("El precio de venta debe ser mayor a cero.");
        }
    }

    /**
     * Inactiva el producto (RN-17). No se elimina fisicamente: los productos con
     * ventas o movimientos se conservan para los reportes historicos (RF-07).
     */
    @Transactional
    public ProductoDto inactivar(Long id, Long actorId) {
        Producto p = buscar(id);
        p.setActivo(false);
        p.setActualizadoEn(Instant.now());
        auditoria.registrar(actorId, "INACTIVAR_PRODUCTO", "Producto id " + id);
        return ProductoDto.desde(productoRepository.save(p));
    }

    @Transactional
    public ProductoDto activar(Long id, Long actorId) {
        Producto p = buscar(id);
        p.setActivo(true);
        p.setActualizadoEn(Instant.now());
        auditoria.registrar(actorId, "ACTIVAR_PRODUCTO", "Producto id " + id);
        return ProductoDto.desde(productoRepository.save(p));
    }

    private void aplicarCambioPrecio(Producto p, BigDecimal nuevoPrecio, Long actorId) {
        BigDecimal anterior = p.getPrecioVenta();
        if (anterior != null && anterior.compareTo(nuevoPrecio) == 0) {
            return;
        }
        p.setPrecioVenta(nuevoPrecio);
        p.setActualizadoEn(Instant.now());
        HistorialPrecios h = new HistorialPrecios();
        h.setProducto(p);
        h.setPrecioAnterior(anterior);
        h.setPrecioNuevo(nuevoPrecio);
        h.setUsuarioId(actorId);
        h.setFecha(Instant.now());
        historialRepository.save(h);
        auditoria.registrar(actorId, "ACTUALIZAR_PRECIO", "Producto id " + p.getId());
    }

    private Producto buscar(Long id) {
        return productoRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontrado("No existe el producto con id " + id + "."));
    }

    private String resolverCodigoEdicion(String codigoNuevo, Producto actual) {
        if (codigoNuevo == null || codigoNuevo.isBlank()) {
            return actual.getCodigoBarras();
        }
        String c = NormalizadorCodigo.normalizar(codigoNuevo);
        if (!c.equals(actual.getCodigoBarras()) && productoRepository.existsByCodigoBarras(c)) {
            throw new ErrorNegocio("Ya existe un producto con el codigo de barras '" + c + "'.");
        }
        return c;
    }

    private String resolverCodigo(String codigo) {
        if (codigo == null || codigo.isBlank()) {
            // RN-15: generar codigo interno EAN-13
            return GeneradorCodigoInterno.generar(String.valueOf(System.currentTimeMillis()));
        }
        String c = NormalizadorCodigo.normalizar(codigo);
        if (c.length() != 13 && c.length() != 12 && c.length() != 8) {
            // Si no cumple formato tipico, tratarlo como interno? pero normalizar
        }
        return c;
    }
}
