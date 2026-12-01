package com.soledad.inventariopapeleria.inventario.repositorio;

import com.soledad.inventariopapeleria.inventario.dominio.ConteoSesion;
import com.soledad.inventariopapeleria.inventario.dominio.EstadoConteo;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Persiste sesiones de conteo y serializa sus cambios de estado (RN-46). */
public interface ConteoSesionRepository extends JpaRepository<ConteoSesion, Long> {

    /** Abre una sesión si el índice parcial permite la inserción. */
    @Modifying
    @Query(value = """
            INSERT INTO conteo_sesion (estado, creado_por, creado_en)
            VALUES ('ABIERTA', :usuarioId, :ahora)
            ON CONFLICT (estado) WHERE estado = 'ABIERTA' DO NOTHING
            """, nativeQuery = true)
    int abrir(Long usuarioId, Instant ahora);

    /** Obtiene la sesión del estado solicitado. Se usa para descubrir la única abierta. */
    Optional<ConteoSesion> findByEstado(EstadoConteo estado);

    /** Bloquea la sesión para capturar, aplicar o cancelar en exclusión mutua. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ConteoSesion s WHERE s.id = :id")
    Optional<ConteoSesion> bloquearPorId(Long id);
}
