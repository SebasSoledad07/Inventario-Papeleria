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

    /** Crea el producto según los permisos del actor y registra su alta (RN-20, RN-48). */
    @Transactional
    public ProductoDto crear(ProductoRequest req, Long actorId, boolean esAdmin) {
        if (esAdmin) {
            validarPrecio(req.precioVenta());
        } else if (req.precioVenta() != null) {
            throw new AccessDeniedException("Solo un administrador puede fijar el precio.");
        }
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
        p.setActivo(esAdmin);
        Instant ahora = Instant.now();
        p.setCreadoEn(ahora);
        p.setActualizadoEn(ahora);
        Producto guardado = productoRepository.save(p);
        auditoria.registrar(actorId, "CREAR_PRODUCTO", "Producto: " + guardado.getCodigoBarras());
        if (esAdmin) {
            registrarPrecio(guardado, null, req.precioVenta(), actorId);
        }
        int inicial = req.stockInicial() == null ? 0 : req.stockInicial();
        eventos.publishEvent(new ProductoCreado(guardado.getId(), inicial, actorId));
        return ProductoDto.desde(guardado);
    }

    @Transactional(readOnly = true)
    public ProductoDto buscarPorCodigo(String codigo) {
        String c = NormalizadorCodigo.normalizar(codigo);
        return productoRepository.findByCodigoBarrasAndActivoTrue(c).map(ProductoDto::desde)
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

    /** Consulta los productos que requieren gestión fuera del catálogo de venta (RN-17, RN-48). */
    @Transactional(readOnly = true)
    public List<ProductoDto> listarInactivos() {
        return productoRepository.findAllByActivoFalseOrderByNombreAsc().stream().map(ProductoDto::desde).toList();
    }

    /**
     * Edita todos los datos del producto y, si cambia, su precio con historial
     * (RF-05, RN-07). El stock no se toca aqui: solo lo modifica inventario
     * (RN-20).
     */
    @Transactional
    public ProductoDto actualizar(Long id, ProductoRequest req, Long actorId, boolean esAdmin) {
        Producto p = buscar(id);
        // RN-44: bodega puede reenviar el precio vigente como parte de una edición.
        if (!esAdmin && req.precioVenta() != null
                && (p.getPrecioVenta() == null || req.precioVenta().compareTo(p.getPrecioVenta()) != 0)) {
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
        Producto p = buscar(id);
        aplicarCambioPrecio(p, nuevoPrecio, actorId);
        return ProductoDto.desde(p);
    }

    private void validarPrecio(BigDecimal precio) {
        if (precio == null || precio.signum() <= 0) {
            throw new ErrorNegocio("El precio de venta debe ser mayor a cero.");
        }
        if (precio.stripTrailingZeros().scale() > 0 || precio.compareTo(BigDecimal.valueOf(999_999_999_999L)) > 0) {
            throw new ErrorNegocio("El precio de venta debe ser un valor en pesos enteros de hasta 12 dígitos.");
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

    /** Activa un producto con un precio vigente (RN-05, RN-48). */
    @Transactional
    public ProductoDto activar(Long id, Long actorId) {
        Producto p = buscar(id);
        validarPrecio(p.getPrecioVenta());
        p.setActivo(true);
        p.setActualizadoEn(Instant.now());
        auditoria.registrar(actorId, "ACTIVAR_PRODUCTO", "Producto id " + id);
        return ProductoDto.desde(productoRepository.save(p));
    }

    private void aplicarCambioPrecio(Producto p, BigDecimal nuevoPrecio, Long actorId) {
        validarPrecio(nuevoPrecio);
        BigDecimal anterior = p.getPrecioVenta();
        if (anterior != null && anterior.compareTo(nuevoPrecio) == 0) {
            return;
        }
        p.setPrecioVenta(nuevoPrecio);
        p.setActualizadoEn(Instant.now());
        registrarPrecio(p, anterior, nuevoPrecio, actorId);
    }

    private void registrarPrecio(Producto p, BigDecimal anterior, BigDecimal nuevoPrecio, Long actorId) {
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
        return productoRepository.bloquearPorId(id)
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
