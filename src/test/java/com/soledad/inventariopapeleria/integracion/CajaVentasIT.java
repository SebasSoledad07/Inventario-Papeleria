package com.soledad.inventariopapeleria.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soledad.inventariopapeleria.usuario.dominio.Rol;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Verifica las transacciones y los permisos de caja a través de la API real. */
@SpringBootTest(properties = {"ADMIN_INICIAL_USUARIO=", "ADMIN_INICIAL_CLAVE="})
@AutoConfigureMockMvc
@Import(PostgresPruebas.class)
class CajaVentasIT {

    private static final String CLAVE_PRUEBA = UUID.randomUUID().toString();
    private static final String APERTURA = """
            {"baseEfectivo": 10000}
            """;

    @Autowired
    private MockMvc api;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PasswordEncoder codificador;

    @BeforeEach
    void reiniciarDatos() {
        jdbc.sql("TRUNCATE TABLE usuarios, categorias RESTART IDENTITY CASCADE").update();
        jdbc.sql("UPDATE consecutivos SET ultimo = 0 WHERE nombre = 'VENTA'").update();
    }

    @Test
    void exigeSesionParaAbrirCaja() throws Exception {
        api.perform(post("/api/caja/abrir").contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isUnauthorized());
        assertThat(entero("SELECT count(*) FROM cajas")).isZero();
    }

    @Test
    void bodegueroNoPuedeAbrirCajaNiConfirmarVenta() throws Exception {
        var bodeguero = iniciarSesion("bodega", Rol.BODEGUERO);
        api.perform(post("/api/caja/abrir").session(bodeguero)
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isForbidden());
        confirmar(bodeguero, venta(1L, 1, 1_000)).andExpect(status().isForbidden());
        assertThat(entero("SELECT count(*) FROM cajas")).isZero();
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
    }

    @Test
    void soloAdministradorPuedeAnularYLaDevolucionSeRegistra_RN38_RN44() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        var administrador = iniciarSesion("administracion", Rol.ADMIN);
        long producto = crearProducto(1);
        abrirCaja(cajero);
        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk());
        long ventaId = jdbc.sql("SELECT id FROM ventas").query(Long.class).single();

        anular(cajero, ventaId).andExpect(status().isBadRequest());
        assertThat(stock(producto)).isZero();
        assertThat(entero("SELECT count(*) FROM ventas WHERE estado = 'CONFIRMADA'")).isEqualTo(1);

        anular(administrador, ventaId).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ANULADA"));
        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo = 'DEVOLUCION_VENTA'"))
                .isEqualTo(1);
    }

    @Test
    void dosCajerosCompitenPorLaUltimaUnidad_RN19_RN31_RN37() throws Exception {
        var cajeroA = iniciarSesion("caja_a", Rol.CAJERO);
        var cajeroB = iniciarSesion("caja_b", Rol.CAJERO);
        abrirCaja(cajeroA);
        abrirCaja(cajeroB);
        long producto = crearProducto(1);
        String solicitud = venta(producto, 1, 1_000);
        var inicio = new CyclicBarrier(2);

        try (var ejecutor = Executors.newFixedThreadPool(2)) {
            var respuestaA = ejecutor.submit(cobroConcurrente(cajeroA, solicitud, inicio));
            var respuestaB = ejecutor.submit(cobroConcurrente(cajeroB, solicitud, inicio));
            assertThat(new int[] {respuestaA.get(20, TimeUnit.SECONDS), respuestaB.get(20, TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200, 400);
        }

        assertThat(stock(producto)).isZero();
        assertThat(entero("SELECT count(*) FROM ventas WHERE estado = 'CONFIRMADA' AND consecutivo = 1"))
                .isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM pagos_venta")).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo = 'SALIDA_VENTA'"))
                .isEqualTo(1);
        assertThat(entero("SELECT ultimo FROM consecutivos WHERE nombre = 'VENTA'")).isEqualTo(1);
    }

    @Test
    void cajaCerradaRechazaLaConfirmacion_RN42() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long producto = crearProducto(1);
        abrirCaja(cajero);
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        api.perform(post("/api/caja/{id}/cerrar", cajaId).session(cajero)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"efectivoContado\":10000}"))
                .andExpect(status().isOk());

        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isBadRequest());
        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
    }

    @Test
    void revierteTodaLaVentaSiFallaElSegundoDescuentoDeStock_RN31_RN37() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        abrirCaja(cajero);
        long producto = crearProducto(1);
        // Cada línea pasa la lectura inicial. El segundo descuento falla tras el primero.
        String solicitud = """
                {"items":[{"productoId":%d,"cantidad":1},{"productoId":%d,"cantidad":1}],
                 "pagos":[{"medio":"EFECTIVO","valor":2000}]}
                """.formatted(producto, producto);

        confirmar(cajero, solicitud).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("Disponible: 0")));

        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
        assertThat(entero("SELECT count(*) FROM detalle_venta")).isZero();
        assertThat(entero("SELECT count(*) FROM pagos_venta")).isZero();
        assertThat(entero("SELECT count(*) FROM movimientos_inventario")).isZero();
        assertThat(entero("SELECT count(*) FROM auditoria WHERE accion IN ('DESCONTAR_STOCK', 'CONFIRMAR_VENTA')"))
                .isZero();
        assertThat(entero("SELECT ultimo FROM consecutivos WHERE nombre = 'VENTA'")).isZero();

        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.consecutivo").value(1));
    }

    private MockHttpSession iniciarSesion(String usuario, Rol rol) throws Exception {
        jdbc.sql("INSERT INTO usuarios (usuario, nombre, rol, clave) VALUES (?, ?, ?, ?)")
                .params(usuario, usuario, rol.name(), codificador.encode(CLAVE_PRUEBA)).update();
        var sesion = api.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"%s\",\"clave\":\"%s\"}".formatted(usuario, CLAVE_PRUEBA)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        assertThat(sesion).isInstanceOf(MockHttpSession.class);
        api.perform(get("/api/auth/sesion").session((MockHttpSession) sesion))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rol").value(rol.name()));
        return (MockHttpSession) sesion;
    }

    private void abrirCaja(MockHttpSession sesion) throws Exception {
        api.perform(post("/api/caja/abrir").session(sesion)
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isOk());
    }

    private ResultActions confirmar(MockHttpSession sesion, String solicitud) throws Exception {
        return api.perform(post("/api/venta").session(sesion)
                .contentType(MediaType.APPLICATION_JSON).content(solicitud));
    }

    private ResultActions anular(MockHttpSession sesion, long ventaId) throws Exception {
        return api.perform(post("/api/venta/{id}/anular", ventaId).session(sesion)
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Prueba de caja\"}"));
    }

    private Callable<Integer> cobroConcurrente(MockHttpSession sesion, String solicitud, CyclicBarrier inicio) {
        return () -> {
            inicio.await(10, TimeUnit.SECONDS);
            return confirmar(sesion, solicitud).andReturn().getResponse().getStatus();
        };
    }

    private long crearProducto(int stock) {
        return jdbc.sql("""
                WITH categoria AS (INSERT INTO categorias (nombre) VALUES ('Papelería') RETURNING id)
                INSERT INTO productos (codigo_barras, nombre, categoria_id, unidad, tarifa_iva, precio_venta, stock)
                SELECT '2000000000008', 'Cuaderno', id, 'UNIDAD', '19', 1000, ? FROM categoria RETURNING id
                """).param(stock).query(Long.class).single();
    }

    private int stock(long productoId) {
        return jdbc.sql("SELECT stock FROM productos WHERE id = ?").param(productoId).query(Integer.class).single();
    }

    private int entero(String consulta) {
        return jdbc.sql(consulta).query(Integer.class).single();
    }

    private static String venta(long productoId, int cantidad, int pago) {
        return """
                {"items":[{"productoId":%d,"cantidad":%d}],"pagos":[{"medio":"EFECTIVO","valor":%d}]}
                """.formatted(productoId, cantidad, pago);
    }
}
