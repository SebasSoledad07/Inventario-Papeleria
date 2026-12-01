package com.soledad.inventariopapeleria.inventario.repositorio;

import com.soledad.inventariopapeleria.inventario.dominio.ConteoDetalle;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Acceso a las capturas almacenadas por sesión y producto (RN-46). */
public interface ConteoDetalleRepository extends JpaRepository<ConteoDetalle, Long> {

    /** Busca la última captura de un producto en una sesión. */
    Optional<ConteoDetalle> findBySesionIdAndProductoId(Long sesionId, Long productoId);

    /** Lista las capturas en orden de producto, también usado al aplicar el conteo. */
    List<ConteoDetalle> findAllBySesionIdOrderByProductoId(Long sesionId);
}
