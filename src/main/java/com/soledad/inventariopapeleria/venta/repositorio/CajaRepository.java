package com.soledad.inventariopapeleria.venta.repositorio;

import com.soledad.inventariopapeleria.venta.dominio.Caja;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CajaRepository extends JpaRepository<Caja, Long> {

    Optional<Caja> findFirstByUsuarioIdAndEstadoOrderByAperturaDesc(Long usuarioId, String estado);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Caja c where c.id = :id")
    Optional<Caja> bloquearPorId(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Caja> findFirstParaActualizarByUsuarioIdAndEstadoOrderByAperturaDesc(Long usuarioId, String estado);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Caja c where c.id = (select v.caja.id from Venta v where v.id = :ventaId)")
    Optional<Caja> bloquearPorVentaId(@Param("ventaId") Long ventaId);

    List<Caja> findByUsuarioIdOrderByAperturaDesc(Long usuarioId);
}
