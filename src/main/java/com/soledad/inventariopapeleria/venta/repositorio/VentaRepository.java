package com.soledad.inventariopapeleria.venta.repositorio;

import com.soledad.inventariopapeleria.venta.dominio.Venta;
import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface VentaRepository extends JpaRepository<Venta, Long>, JpaSpecificationExecutor<Venta> {

    Optional<Venta> findByConsecutivo(Integer consecutivo);

    List<Venta> findByCajaId(Long cajaId);

    /**
     * Consulta ventas de la más reciente a la más antigua con los filtros recibidos (RF-27).
     *
     * @param desde fecha inicial inclusiva, opcional (RN-39)
     * @param hasta fecha final inclusiva, opcional (RN-39)
     * @param cajeroId identificador del cajero, opcional
     * @param clienteId identificador del cliente, opcional
     * @param consecutivo consecutivo exacto de la venta, opcional
     * @return ventas que cumplen todos los filtros indicados
     */
    default List<Venta> buscar(Instant desde, Instant hasta, Long cajeroId, Long clienteId, Integer consecutivo) {
        return findAll((venta, consulta, criterios) -> {
            var filtros = new ArrayList<Predicate>();
            if (desde != null) {
                filtros.add(criterios.greaterThanOrEqualTo(venta.<Instant>get("fecha"), desde));
            }
            if (hasta != null) {
                filtros.add(criterios.lessThanOrEqualTo(venta.<Instant>get("fecha"), hasta));
            }
            if (cajeroId != null) {
                filtros.add(criterios.equal(venta.get("usuario").get("id"), cajeroId));
            }
            if (clienteId != null) {
                filtros.add(criterios.equal(venta.get("cliente").get("id"), clienteId));
            }
            if (consecutivo != null) {
                filtros.add(criterios.equal(venta.get("consecutivo"), consecutivo));
            }
            return criterios.and(filtros);
        }, Sort.by(Sort.Direction.DESC, "fecha"));
    }
}
