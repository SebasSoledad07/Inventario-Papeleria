package com.soledad.inventariopapeleria.producto.repositorio;

import com.soledad.inventariopapeleria.producto.dominio.Producto;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductoRepository extends JpaRepository<Producto, Long> {

    Optional<Producto> findByCodigoBarrasAndActivoTrue(String codigoBarras);

    /** Bloquea el producto mientras se modifica su precio o estado (RN-07, RN-48). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Producto p WHERE p.id = :id")
    Optional<Producto> bloquearPorId(@Param("id") Long id);

    boolean existsByCodigoBarras(String codigoBarras);

    @Query(value = "SELECT * FROM productos p WHERE activo "
            + "AND (lower(f_unaccent(p.nombre)) LIKE '%' || lower(f_unaccent(:texto)) || '%' "
            + "OR lower(f_unaccent(p.nombre)) % lower(f_unaccent(:texto))) "
            + "ORDER BY similarity(lower(f_unaccent(p.nombre)), lower(f_unaccent(:texto))) DESC "
            + "LIMIT 20", nativeQuery = true)
    List<Producto> buscarPorNombreSimilar(@Param("texto") String texto);

    List<Producto> findAllByActivoTrueOrderByNombreAsc();

    List<Producto> findAllByActivoFalseOrderByNombreAsc();
}
