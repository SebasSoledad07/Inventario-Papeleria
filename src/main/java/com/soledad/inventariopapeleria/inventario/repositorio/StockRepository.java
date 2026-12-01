package com.soledad.inventariopapeleria.inventario.repositorio;

import com.soledad.inventariopapeleria.producto.dominio.Producto;
import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Bloqueos y escrituras explícitas de stock para el módulo de inventario (RN-20). */
public interface StockRepository extends Repository<Producto, Long> {

    /** Bloquea los productos antes de leer sus saldos y costos, en orden de id (RN-23). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Producto p WHERE p.id IN :ids ORDER BY p.id")
    List<Producto> bloquearPorIds(@Param("ids") List<Long> ids);

    /** Reserva los saldos por ajustar sin esperar a una venta que ya los esté modificando (RN-46). */
    @Query(value = "SELECT id FROM productos WHERE id IN (:ids) ORDER BY id FOR NO KEY UPDATE NOWAIT",
            nativeQuery = true)
    List<Long> bloquearSinEsperar(@Param("ids") List<Long> ids);

    /**
     * Descuenta stock de forma segura (RN-19): solo actualiza si hay unidades
     * suficientes. Devuelve el numero de filas afectadas.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE productos SET stock = stock - :cantidad WHERE id = :id AND stock >= :cantidad",
            nativeQuery = true)
    int descontarStock(@Param("id") Long id, @Param("cantidad") int cantidad);

    /** Incrementa el saldo de un producto existente. Devuelve el número de filas afectadas. */
    @Modifying(flushAutomatically = true)
    @Query(value = "UPDATE productos SET stock = stock + :cantidad WHERE id = :id", nativeQuery = true)
    int incrementarStock(@Param("id") Long id, @Param("cantidad") int cantidad);
}
