package com.soledad.inventariopapeleria.unitarias.inventario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.soledad.inventariopapeleria.auditoria.servicio.AuditoriaService;
import com.soledad.inventariopapeleria.error.RecursoNoEncontrado;
import com.soledad.inventariopapeleria.inventario.dominio.ConteoDetalle;
import com.soledad.inventariopapeleria.inventario.dominio.ConteoSesion;
import com.soledad.inventariopapeleria.inventario.dominio.EstadoConteo;
import com.soledad.inventariopapeleria.inventario.repositorio.ConteoDetalleRepository;
import com.soledad.inventariopapeleria.inventario.repositorio.ConteoSesionRepository;
import com.soledad.inventariopapeleria.inventario.repositorio.StockRepository;
import com.soledad.inventariopapeleria.inventario.servicio.ConteoFisicoService;
import com.soledad.inventariopapeleria.inventario.servicio.InventarioService;
import com.soledad.inventariopapeleria.producto.repositorio.ProductoRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Verifica el uso del saldo capturado y la delegación de los ajustes (RN-46). */
@ExtendWith(MockitoExtension.class)
class ConteoFisicoServiceTest {

    @Mock private ConteoSesionRepository sesiones;
    @Mock private ConteoDetalleRepository detalles;
    @Mock private ProductoRepository productos;
    @Mock private StockRepository stock;
    @Mock private InventarioService inventario;
    @Mock private AuditoriaService auditoria;
    @Mock private ConteoSesion sesion;

    @InjectMocks private ConteoFisicoService servicio;

    @BeforeEach
    void sesionAbierta() {
        when(sesiones.bloquearPorId(1L)).thenReturn(Optional.of(sesion));
        when(sesion.getEstado()).thenReturn(EstadoConteo.ABIERTA);
    }

    @Test
    void ajustaSoloLasDiferenciasDelSaldoCapturado_RN46() {
        when(detalles.findAllBySesionIdOrderByProductoId(1L))
                .thenReturn(List.of(captura(1L, 12), captura(2L, 7), captura(3L, 10)));

        assertThat(servicio.aplicar(1L, 25L).ajustesAplicados()).isEqualTo(2);

        verify(stock).bloquearSinEsperar(List.of(1L, 2L));
        verify(inventario).ajustarPositivo(1L, 2, "conteo físico", 25L);
        verify(inventario).ajustarNegativo(2L, 3, "conteo físico", 25L);
        verify(sesion).aplicar(eq(25L), any(Instant.class));
        verifyNoInteractions(productos);
    }

    @Test
    void productoInexistenteNoDejaCaptura_RN46() {
        when(productos.findById(8L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servicio.registrar(1L, 8L, 2)).isInstanceOf(RecursoNoEncontrado.class);
        verifyNoInteractions(detalles, stock, inventario);
    }

    private static ConteoDetalle captura(Long productoId, int cantidad) {
        var detalle = new ConteoDetalle(1L, productoId);
        detalle.capturar(cantidad, 10, Instant.EPOCH);
        return detalle;
    }
}
