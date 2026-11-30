package com.soledad.inventariopapeleria.venta.repositorio;

import com.soledad.inventariopapeleria.venta.dominio.Consecutivo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ConsecutivoRepository extends JpaRepository<Consecutivo, String> {

    // RN-31: recuperar la fila de RETURNING dentro de la transacción de venta.
    @Query(value = """
            WITH siguiente AS (
                UPDATE consecutivos SET ultimo = ultimo + 1 WHERE nombre = 'VENTA' RETURNING ultimo
            )
            SELECT ultimo FROM siguiente
            """, nativeQuery = true)
    Integer obtenerSiguienteConsecutivoVenta();
}
