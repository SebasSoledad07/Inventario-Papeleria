package com.soledad.inventariopapeleria.inventario.repositorio;

import com.soledad.inventariopapeleria.producto.dominio.Producto;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StockRepository extends JpaRepository<Producto, Long> {

    /** Bloquea los productos antes de leer sus saldos y costos, en orden de id (RN-23). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Producto p WHERE p.id IN :ids ORDER BY p.id")
    List<Producto> bloquearPorIds(@Param("ids") List<Long> ids);

    /**
     * Descuenta stock de forma segura (RN-19): solo actualiza si hay unidades
     * suficientes. Devuelve el numero de filas afectadas.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Producto p SET p.stock = p.stock - :cantidad WHERE p.id = :id AND p.stock >= :cantidad")
    int descontarStock(@Param("id") Long id, @Param("cantidad") int cantidad);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Producto p SET p.stock = p.stock + :cantidad WHERE p.id = :id")
    int incrementarStock(@Param("id") Long id, @Param("cantidad") int cantidad);
}
