package com.soledad.inventariopapeleria.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soledad.inventariopapeleria.usuario.dominio.Rol;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Verifica las transacciones y los permisos de caja a través de la API real. */
@SpringBootTest(properties = {"ADMIN_INICIAL_USUARIO=", "ADMIN_INICIAL_CLAVE="})
@AutoConfigureMockMvc
@Import(PostgresPruebas.class)
@ActiveProfiles("dev")
class CajaVentasIT {

    private static final String SESIONES_CONTEO = "/api/inventario/conteo-fisico/sesiones";
    private static final String CLAVE_PRUEBA = UUID.randomUUID().toString();
    private static final String APERTURA = """
            {"baseEfectivo": 10000}
            """;

    @Autowired
    private MockMvc api;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource datos;

    @Autowired
    private PasswordEncoder codificador;

    @BeforeEach
    void reiniciarDatos() {
        jdbc.sql("TRUNCATE TABLE usuarios, categorias, proveedores, clientes RESTART IDENTITY CASCADE").update();
        jdbc.sql("UPDATE consecutivos SET ultimo = 0 WHERE nombre = 'VENTA'").update();
    }

    @Test
    void listaVentasConYSinFiltros_RF27_RN39() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        api.perform(get("/api/venta").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        long productoId = crearProducto(2);
        abrirCaja(admin);
        abrirCaja(cajero);
        confirmar(admin, venta(productoId, 1, 1_000)).andExpect(status().isOk());
        confirmar(cajero, venta(productoId, 1, 1_000)).andExpect(status().isOk());

        long clienteId = jdbc.sql("""
                INSERT INTO clientes (tipo_documento, numero_documento, nombre)
                VALUES ('CC', '12345', 'Cliente de prueba') RETURNING id
                """).query(Long.class).single();
        String fechaPrimera = "2026-11-29T09:00:00-05:00";
        String fechaSegunda = "2026-11-30T10:00:00-05:00";
        jdbc.sql("UPDATE ventas SET fecha = ?, cliente_id = ? WHERE consecutivo = 1")
                .params(OffsetDateTime.parse(fechaPrimera), clienteId).update();
        jdbc.sql("UPDATE ventas SET fecha = ? WHERE consecutivo = 2")
                .param(OffsetDateTime.parse(fechaSegunda)).update();
        int cajeroId = entero("SELECT id FROM usuarios WHERE usuario = 'caja'");

        api.perform(get("/api/venta").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(2, 1)));
        api.perform(get("/api/venta").session(cajero).param("desde", fechaSegunda))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(2)));
        api.perform(get("/api/venta").session(admin).param("hasta", fechaPrimera))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(1)));
        api.perform(get("/api/venta").session(admin).param("consecutivo", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(1)));
        api.perform(get("/api/venta").session(admin).param("cajeroId", String.valueOf(cajeroId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(2)));
        api.perform(get("/api/venta").session(admin).param("clienteId", String.valueOf(clienteId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].consecutivo", contains(1)));
        api.perform(get("/api/venta").session(admin).param("desde", fechaPrimera).param("hasta", fechaSegunda)
                        .param("cajeroId", String.valueOf(cajeroId)).param("clienteId", String.valueOf(clienteId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void exigeSesionParaAbrirCaja() throws Exception {
        api.perform(post("/api/caja/abrir").with(CajaVentasIT::conTokenCsrf)
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isUnauthorized());
        assertThat(entero("SELECT count(*) FROM cajas")).isZero();
    }

    @Test
    void bodegueroNoPuedeAbrirCajaNiConfirmarVenta() throws Exception {
        var bodeguero = iniciarSesion("bodega", Rol.BODEGUERO);
        api.perform(post("/api/caja/abrir").with(CajaVentasIT::conTokenCsrf).session(bodeguero)
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isForbidden());
        confirmar(bodeguero, venta(1L, 1, 1_000)).andExpect(status().isForbidden());
        assertThat(entero("SELECT count(*) FROM cajas")).isZero();
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
    }

    @Test
    void exigeCookieYCabeceraCsrfEnLoginCajaYLogout_RN49() throws Exception {
        crearUsuario("caja", Rol.CAJERO);
        var tokenInicial = api.perform(get("/api/auth/csrf"))
                .andExpect(status().isNoContent())
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(tokenInicial).isNotNull();

        api.perform(post("/api/auth/login").cookie(tokenInicial)
                        .contentType(MediaType.APPLICATION_JSON).content(credenciales("caja")))
                .andExpect(status().isForbidden());
        var sesion = (MockHttpSession) api.perform(post("/api/auth/login").cookie(tokenInicial)
                        .header("X-XSRF-TOKEN", tokenInicial.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content(credenciales("caja")))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("XSRF-TOKEN", 0))
                .andReturn().getRequest().getSession(false);
        assertThat(sesion).isNotNull();

        var token = api.perform(get("/api/auth/csrf").session(sesion))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getCookie("XSRF-TOKEN");
        assertThat(token).isNotNull();
        assertThat(token.getValue()).isNotEqualTo(tokenInicial.getValue());

        api.perform(post("/api/caja/abrir").session(sesion).cookie(token)
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isForbidden());
        api.perform(post("/api/caja/abrir").session(sesion).cookie(token)
                        .header("X-XSRF-TOKEN", "invalidado")
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isForbidden());
        assertThat(entero("SELECT count(*) FROM cajas")).isZero();
        api.perform(post("/api/caja/abrir").session(sesion).cookie(token)
                        .header("X-XSRF-TOKEN", token.getValue())
                        .contentType(MediaType.APPLICATION_JSON).content(APERTURA))
                .andExpect(status().isOk());

        api.perform(post("/api/auth/logout").session(sesion).cookie(token))
                .andExpect(status().isForbidden());
        api.perform(post("/api/auth/logout").session(sesion).cookie(token)
                        .header("X-XSRF-TOKEN", token.getValue()))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("XSRF-TOKEN", 0));
        assertThat(sesion.isInvalid()).isTrue();
    }

    @Test
    void soloAdminRecibeCostosEnLasConsultasDeProducto_RN44() throws Exception {
        crearProducto(1);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);

        for (String ruta : new String[] {"/api/producto", "/api/producto/buscar?q=Cuaderno",
                "/api/producto/codigo/2000000000008"}) {
            String costo = ruta.contains("/codigo/") ? "$.costo" : "$[0].costo";
            api.perform(get(ruta).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath(costo).value(600));
            for (var sesion : new MockHttpSession[] {cajero, bodega}) {
                api.perform(get(ruta).session(sesion)).andExpect(status().isOk())
                        .andExpect(jsonPath(costo).doesNotHaveJsonPath());
            }
        }
    }

    @Test
    void soloAdminCambiaPrecioYBodegaPuedeEditarCatalogo_RN44() throws Exception {
        long productoId = crearProducto(1);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        String ruta = "/api/producto/" + productoId;
        String cambio = """
                {"nombre":"Cuaderno editado","categoriaId":1,"unidad":"UNIDAD","tarifaIva":"19",
                 "precioVenta":1500,"costo":50}
                """;

        api.perform(put(ruta + "/precio").with(CajaVentasIT::conTokenCsrf).session(bodega).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"precioVenta\":1500}"))
                .andExpect(status().isForbidden());
        api.perform(put(ruta).with(CajaVentasIT::conTokenCsrf).session(bodega).contentType(MediaType.APPLICATION_JSON).content(cambio))
                .andExpect(status().isForbidden());
        api.perform(put(ruta).with(CajaVentasIT::conTokenCsrf).session(cajero).contentType(MediaType.APPLICATION_JSON).content(cambio))
                .andExpect(status().isForbidden());
        assertThat(entero("SELECT precio_venta FROM productos")).isEqualTo(1_000);
        assertThat(entero("SELECT count(*) FROM historial_precios")).isZero();

        String edicionBodega = """
                {"nombre":"Cuaderno editado","categoriaId":1,"unidad":"UNIDAD","tarifaIva":"19","costo":50}
                """;
        api.perform(put(ruta).with(CajaVentasIT::conTokenCsrf).session(bodega).contentType(MediaType.APPLICATION_JSON).content(edicionBodega))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Cuaderno editado"))
                .andExpect(jsonPath("$.precioVenta").value(1_000)).andExpect(jsonPath("$.costo").doesNotHaveJsonPath());
        assertThat(entero("SELECT costo FROM productos")).isEqualTo(600);

        api.perform(put(ruta).with(CajaVentasIT::conTokenCsrf).session(admin).contentType(MediaType.APPLICATION_JSON).content(cambio))
                .andExpect(status().isOk()).andExpect(jsonPath("$.precioVenta").value(1_500))
                .andExpect(jsonPath("$.costo").value(50));
        api.perform(put(ruta + "/precio").with(CajaVentasIT::conTokenCsrf).session(admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"precioVenta\":2000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.precioVenta").value(2_000));
        assertThat(entero("SELECT count(*) FROM historial_precios")).isEqualTo(2);
    }

    @ParameterizedTest
    @EnumSource(Rol.class)
    void matrizDeRolesDelCatalogo_RN17_RN44_RN48(Rol rol) throws Exception {
        long productoId = crearProducto(1);
        var sesion = iniciarSesion("actor", rol);
        boolean admin = rol == Rol.ADMIN;
        boolean gestionaCatalogo = admin || rol == Rol.BODEGUERO;
        String ruta = "/api/producto/" + productoId;
        if (admin) {
            jdbc.sql("UPDATE productos SET activo = false WHERE id = ?").param(productoId).update();
        }

        var alta = darDeAlta(sesion, 1L, "2000000000015", "UNIDAD", 0,
                rol == Rol.BODEGUERO ? null : 1500);
        alta.andExpect(status().is(gestionaCatalogo ? 200 : 403));
        if (gestionaCatalogo) {
            alta.andExpect(jsonPath("$.activo").value(admin));
            if (admin) {
                alta.andExpect(jsonPath("$.precioVenta").value(1500));
                assertThat(entero("""
                        SELECT count(*) FROM historial_precios h JOIN productos p ON h.producto_id = p.id
                        WHERE p.codigo_barras = '2000000000015' AND h.precio_anterior IS NULL
                        AND h.precio_nuevo = 1500
                        """)).isEqualTo(1);
            } else {
                alta.andExpect(jsonPath("$.precioVenta").doesNotExist())
                        .andExpect(jsonPath("$.costo").doesNotHaveJsonPath());
                assertThat(entero("SELECT count(*) FROM productos WHERE precio_venta IS NULL AND NOT activo")).isEqualTo(1);
            }
        }

        api.perform(get("/api/producto/inactivos").session(sesion))
                .andExpect(status().is(admin ? 200 : 403));
        api.perform(put(ruta + "/precio").with(CajaVentasIT::conTokenCsrf).session(sesion)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precioVenta\":2000}"))
                .andExpect(status().is(admin ? 200 : 403));
        assertThat(jdbc.sql("SELECT precio_venta FROM productos WHERE id = ?")
                .param(productoId).query(Integer.class).single()).isEqualTo(admin ? 2000 : 1000);

        api.perform(put(ruta + "/activar").with(CajaVentasIT::conTokenCsrf).session(sesion))
                .andExpect(status().is(admin ? 200 : 403));
        api.perform(delete(ruta).with(CajaVentasIT::conTokenCsrf).session(sesion))
                .andExpect(status().isMethodNotAllowed());
        assertThat(stock(productoId)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT activo FROM productos WHERE id = ?")
                .param(productoId).query(Boolean.class).single()).isTrue();
        api.perform(put(ruta + "/inactivar").with(CajaVentasIT::conTokenCsrf).session(sesion))
                .andExpect(status().is(gestionaCatalogo ? 200 : 403));
        assertThat(jdbc.sql("SELECT activo FROM productos WHERE id = ?")
                .param(productoId).query(Boolean.class).single()).isEqualTo(!gestionaCatalogo);
    }

    @Test
    void precioPendienteSoloSeFijaPorAdminAntesDeActivar_RN05_RN07_RN17_RN48() throws Exception {
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long categoriaId = crearCategoria();
        String codigo = "2000000000008";
        darDeAlta(bodega, categoriaId, codigo, "UNIDAD", 0, 1500).andExpect(status().isForbidden());
        darDeAlta(bodega, categoriaId, codigo, "UNIDAD", 0, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));
        long productoId = jdbc.sql("SELECT id FROM productos").query(Long.class).single();
        String ruta = "/api/producto/" + productoId;

        api.perform(put(ruta).with(CajaVentasIT::conTokenCsrf).session(bodega)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"nombre":"Cuaderno","categoriaId":%d,"unidad":"UNIDAD","tarifaIva":"19","precioVenta":1500}
                                """.formatted(categoriaId)))
                .andExpect(status().isForbidden());
        api.perform(put(ruta + "/activar").with(CajaVentasIT::conTokenCsrf).session(admin))
                .andExpect(status().isBadRequest());
        assertThatThrownBy(() -> jdbc.sql("UPDATE productos SET activo = true WHERE id = ?").param(productoId).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_producto_activo_con_precio");
        assertThat(entero("SELECT count(*) FROM historial_precios")).isZero();

        api.perform(put(ruta + "/precio").with(CajaVentasIT::conTokenCsrf).session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precioVenta\":1500}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));
        assertThat(entero("""
                SELECT count(*) FROM historial_precios h JOIN usuarios u ON h.usuario_id = u.id
                WHERE h.precio_anterior IS NULL AND h.precio_nuevo = 1500 AND u.usuario = 'admin' AND h.fecha IS NOT NULL
                """)).isEqualTo(1);
        api.perform(get("/api/producto/inactivos").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(productoId));
        api.perform(get("/api/producto").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        api.perform(get("/api/producto/buscar").param("q", "Cuaderno").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        api.perform(get("/api/producto/codigo/{codigo}", codigo).session(admin)).andExpect(status().isNotFound());

        api.perform(put(ruta + "/activar").with(CajaVentasIT::conTokenCsrf).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
        api.perform(get("/api/producto/codigo/{codigo}", codigo).session(bodega))
                .andExpect(status().isOk()).andExpect(jsonPath("$.precioVenta").value(1500))
                .andExpect(jsonPath("$.costo").doesNotHaveJsonPath());
    }

    @Test
    void bodegaPuedeRegistrarComprasPeroSoloAdminConsultaSusCostos_RN44() throws Exception {
        long productoId = crearProducto(1);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        long proveedorId = crearProveedorCompra();
        String ruta = "/api/inventario/compras";
        api.perform(post(ruta).with(CajaVentasIT::conTokenCsrf).session(bodega).contentType(MediaType.APPLICATION_JSON).content("""
                        {"proveedorId":%d,"numeroFactura":"F-001",
                         "detalle":[{"productoId":%d,"cantidad":2,"costoUnitario":500}]}
                        """.formatted(proveedorId, productoId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.detalle[0].costoUnitario").doesNotHaveJsonPath());

        long compraId = jdbc.sql("SELECT id FROM compras").query(Long.class).single();
        api.perform(get(ruta + "/" + compraId).session(bodega)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detalle[0].costoUnitario").doesNotHaveJsonPath());
        api.perform(get(ruta + "/" + compraId).session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detalle[0].costoUnitario").value(500));
    }

    @Test
    void altaConStockRegistraUnaEntradaInicialEnElKardex_RN20_RN21() throws Exception {
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        long categoriaId = crearCategoria();

        darDeAlta(bodega, categoriaId, "2000000000008", "UNIDAD", 7, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(7));

        long productoId = jdbc.sql("SELECT id FROM productos").query(Long.class).single();
        assertThat(stock(productoId)).isEqualTo(7);
        api.perform(get("/api/inventario/productos/{id}/kardex", productoId).session(bodega))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].productoId").value((int) productoId))
                .andExpect(jsonPath("$[0].tipo").value("STOCK_INICIAL"))
                .andExpect(jsonPath("$[0].cantidad").value(7))
                .andExpect(jsonPath("$[0].stockResultante").value(7))
                .andExpect(jsonPath("$[0].usuarioNombre").value("bodega"))
                .andExpect(jsonPath("$[0].fecha").isNotEmpty())
                .andExpect(jsonPath("$[0].referencia", containsString("2000000000008")));
    }

    @Test
    void altaEnCeroNoGeneraMovimientoYRechazaExistenciasInvalidas_RN19_RN20_RN24() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long categoriaId = crearCategoria();
        darDeAlta(admin, categoriaId, "2000000000008", "UNIDAD", 0)
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(0));
        darDeAlta(admin, categoriaId, "2000000000015", "SERVICIO", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(0));
        darDeAlta(admin, categoriaId, "2000000000022", "UNIDAD", -1).andExpect(status().isBadRequest());
        darDeAlta(admin, categoriaId, "2000000000039", "SERVICIO", 1).andExpect(status().isBadRequest());

        assertThat(entero("SELECT count(*) FROM productos")).isEqualTo(2);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario")).isZero();
    }

    @Test
    void revierteElAltaSiFallaElMovimientoInicial_RN20_RNF08() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long categoriaId = crearCategoria();
        jdbc.sql("""
                ALTER TABLE movimientos_inventario ADD CONSTRAINT prueba_rechazo_stock_inicial
                CHECK (tipo <> 'STOCK_INICIAL')
                """).update();
        try {
            darDeAlta(admin, categoriaId, "2000000000008", "UNIDAD", 4).andExpect(status().isInternalServerError());
            assertThat(entero("SELECT count(*) FROM productos")).isZero();
            assertThat(entero("SELECT count(*) FROM historial_precios")).isZero();
            assertThat(entero("SELECT count(*) FROM movimientos_inventario")).isZero();
            assertThat(entero("SELECT count(*) FROM auditoria WHERE accion = 'CREAR_PRODUCTO'")).isZero();
        } finally {
            jdbc.sql("ALTER TABLE movimientos_inventario DROP CONSTRAINT prueba_rechazo_stock_inicial").update();
        }
        darDeAlta(admin, categoriaId, "2000000000008", "UNIDAD", 4)
                .andExpect(status().isOk()).andExpect(jsonPath("$.stock").value(4));
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo = 'STOCK_INICIAL'")).isEqualTo(1);
    }

    @Test
    void revierteLaCompraCompletaSiFallaElSegundoMovimiento_RN20_RN23_RNF08() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long productoId = crearProducto(10);
        long proveedorId = crearProveedorCompra();
        var primera = lineaCompra(productoId, 10, 1000);
        var segunda = lineaCompra(productoId, 10, 2000);

        jdbc.sql("""
                ALTER TABLE movimientos_inventario ADD CONSTRAINT prueba_rechazo_segunda_entrada
                CHECK (tipo <> 'ENTRADA_COMPRA' OR stock_resultante < 30)
                """).update();
        try {
            registrarCompra(admin, proveedorId, "F-001", primera, segunda)
                    .andExpect(status().isInternalServerError());
            assertThat(stock(productoId)).isEqualTo(10);
            assertThat(entero("SELECT costo FROM productos")).isEqualTo(600);
            assertThat(entero("SELECT count(*) FROM compras")).isZero();
            assertThat(entero("SELECT count(*) FROM detalle_compra")).isZero();
            assertThat(saldosDeCompras(productoId)).isEmpty();
            assertThat(entero("SELECT count(*) FROM auditoria WHERE accion = 'REGISTRAR_COMPRA'")).isZero();
        } finally {
            jdbc.sql("ALTER TABLE movimientos_inventario DROP CONSTRAINT prueba_rechazo_segunda_entrada").update();
        }

        registrarCompra(admin, proveedorId, "F-001", primera, segunda).andExpect(status().isOk());
        assertThat(stock(productoId)).isEqualTo(30);
        assertThat(entero("SELECT costo FROM productos")).isEqualTo(1200);
        assertThat(saldosDeCompras(productoId)).containsExactly(20, 30);
    }

    @Test
    void comprasSimultaneasCalculanElCostoConElSaldoVigente_RN20_RN23() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long cuadernoId = crearProducto(10);
        long lapizId = jdbc.sql("""
                INSERT INTO productos (codigo_barras, nombre, categoria_id, unidad, tarifa_iva, precio_venta, stock, costo)
                SELECT '2000000000015', 'Lápiz', categoria_id, unidad, tarifa_iva, precio_venta, stock, costo
                FROM productos WHERE id = ? RETURNING id
                """).param(cuadernoId).query(Long.class).single();
        long proveedorId = crearProveedorCompra();

        // Las facturas traen los mismos productos en distinto orden y compiten por la primera fila.
        try (var ejecutor = Executors.newFixedThreadPool(2);
             var bloqueo = bloquearFila("SELECT id FROM productos WHERE id = ? FOR UPDATE", cuadernoId)) {
            var primera = ejecutor.submit(() -> registrarCompra(admin, proveedorId, "F-001",
                    lineaCompra(cuadernoId, 10, 1000), lineaCompra(lapizId, 10, 2000)));
            esperarBloqueos(1, null);
            var segunda = ejecutor.submit(() -> registrarCompra(admin, proveedorId, "F-002",
                    lineaCompra(lapizId, 10, 1000), lineaCompra(cuadernoId, 10, 2000)));
            esperarBloqueos(2, null);
            bloqueo.rollback();

            primera.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            segunda.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
        }

        // (10 × 600 + 10 × 1000 + 10 × 2000) / 30 = 1200 en ambos órdenes.
        assertThat(stock(cuadernoId)).isEqualTo(30);
        assertThat(stock(lapizId)).isEqualTo(30);
        assertThat(jdbc.sql("SELECT costo FROM productos ORDER BY id").query(Integer.class).list())
                .containsExactly(1200, 1200);
        assertThat(entero("SELECT count(*) FROM compras")).isEqualTo(2);
        assertThat(saldosDeCompras(cuadernoId)).containsExactly(20, 30);
        assertThat(saldosDeCompras(lapizId)).containsExactly(20, 30);
    }

    @Test
    void lineasRepetidasDeUnaCompraAcumulanStockYCosto_RN23() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long productoId = crearProducto(10);
        long proveedorId = crearProveedorCompra();
        registrarCompra(admin, proveedorId, "F-001", lineaCompra(productoId, 10, 1000),
                lineaCompra(productoId, 10, 2000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.detalle.length()").value(2));

        assertThat(stock(productoId)).isEqualTo(30);
        assertThat(entero("SELECT costo FROM productos")).isEqualTo(1200);
        assertThat(saldosDeCompras(productoId)).containsExactly(20, 30);
    }

    @Test
    void ocultaCostosEnReportesYExportacionesParaBodega_RN44() throws Exception {
        crearProducto(1);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        String reporte = "/api/reporte/productos-sin-movimiento";
        api.perform(get(reporte).session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].costo").value(600));
        api.perform(get(reporte).session(bodega)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nombre").value("Cuaderno"))
                .andExpect(jsonPath("$[0].costo").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].valor_inmovilizado").doesNotHaveJsonPath());
        api.perform(get("/api/reporte/valor-inventario").session(bodega)).andExpect(status().isForbidden());
        api.perform(get("/api/reporte/utilidad-periodo").session(bodega)).andExpect(status().isForbidden());
        api.perform(get("/api/reporte/exportar").param("reporte", "valor-inventario").session(bodega))
                .andExpect(status().isForbidden());
        assertThat(columnasExportadas(bodega)).containsExactly("codigo_barras", "nombre", "stock");
        assertThat(columnasExportadas(admin)).contains("costo", "valor_inmovilizado");
    }

    @Test
    void exigeCredencialesDeAdminActivoPorEncimaDelLimite_RN33_D6() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        crearUsuario("admin", Rol.ADMIN);
        crearUsuario("inactivo", Rol.ADMIN);
        jdbc.sql("UPDATE usuarios SET activo = false WHERE usuario = 'inactivo'").update();
        long adminId = jdbc.sql("SELECT id FROM usuarios WHERE usuario = 'admin'").query(Long.class).single();
        long productoId = crearProducto(1);
        abrirCaja(cajero);

        confirmar(cajero, ventaConDescuento(productoId, 50, 51, ",\"descuentoAutorizadoPor\":" + adminId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("AUTORIZACION_DESCUENTO_REQUERIDA"));
        for (String credenciales : new String[] {autorizacion("admin", "incorrecta"),
                autorizacion("caja", CLAVE_PRUEBA), autorizacion("inactivo", CLAVE_PRUEBA)}) {
            confirmar(cajero, ventaConDescuento(productoId, 50, 51, credenciales))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.codigo").value("AUTORIZACION_DESCUENTO_INVALIDA"));
        }
        assertThat(stock(productoId)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
        assertThat(entero("SELECT count(*) FROM pagos_venta")).isZero();
        assertThat(entero("SELECT count(*) FROM movimientos_inventario")).isZero();
        assertThat(entero("SELECT ultimo FROM consecutivos WHERE nombre = 'VENTA'")).isZero();

        confirmar(cajero, ventaConDescuento(productoId, 50, 51, autorizacion("admin", CLAVE_PRUEBA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.consecutivo").value(1))
                .andExpect(jsonPath("$.descuentoAutorizadoPor").value((int) adminId))
                .andExpect(jsonPath("$.usuarioNombre").value("caja"))
                .andExpect(content().string(not(containsString(CLAVE_PRUEBA))));
        assertThat(entero("SELECT descuento_autorizado_por FROM ventas")).isEqualTo((int) adminId);
        assertThat(entero("SELECT count(*) FROM auditoria WHERE detalle LIKE '%" + CLAVE_PRUEBA + "%'")).isZero();
        api.perform(get("/api/auth/sesion").session(cajero)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rol").value("CAJERO"));
    }

    @Test
    void permiteDescuentoExactamenteEnElLimiteSinAutorizacion_RN33() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long productoId = crearProducto(1);
        abrirCaja(cajero);
        confirmar(cajero, ventaConDescuento(productoId, 50, 50, ""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.descuentoTotal").value(100))
                .andExpect(jsonPath("$.descuentoAutorizadoPor").isEmpty());
    }

    @Test
    void openApiPublicaElCampoDeAutorizacionYMarcaLaClaveSoloEscritura_D6() throws Exception {
        api.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/producto'].post").exists())
                .andExpect(jsonPath("$.components.schemas.VentaRequest.properties.autorizacionDescuento").exists())
                .andExpect(jsonPath("$.components.schemas.VentaRequest.properties.descuentoAutorizadoPor")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.components.schemas.AutorizacionDescuentoRequest.properties.clave.writeOnly")
                        .value(true));
    }

    @Test
    void decodificaYEncuentraElProductoConNombreYPrecioEnMenosDeUnSegundo_RF06_RF11_RN01() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        crearProducto(3);
        String codigo = "2000000000008";
        byte[] etiqueta = api.perform(get("/api/codigos/{codigo}/etiqueta", codigo).session(cajero))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var foto = new MockMultipartFile("archivo", "etiqueta.png", MediaType.IMAGE_PNG_VALUE, etiqueta);

        assertTimeout(Duration.ofSeconds(1), () -> {
            api.perform(multipart("/api/codigos/decodificar").file(foto)
                            .with(CajaVentasIT::conTokenCsrf).session(cajero))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.codigo").value(codigo));
            api.perform(get("/api/producto/codigo/{codigo}", codigo).session(cajero))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.nombre").value("Cuaderno"))
                    .andExpect(jsonPath("$.precioVenta").value(1000));
        });
    }

    @Test
    void confirmaUnaSalidaPorProductoEIncluyeIvaRedondeadoPorLinea_RN11_RN37() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long primero = crearProducto(5);
        long segundo = productoDeReporte("2000000000015", "Lápiz", 3, 0, true);
        jdbc.sql("UPDATE productos SET precio_venta = 3 WHERE id = ?").param(primero).update();
        abrirCaja(admin);
        confirmar(admin, """
                {"items":[{"productoId":%d,"cantidad":1},{"productoId":%d,"cantidad":1},{"productoId":%d,"cantidad":1}],
                 "pagos":[{"medio":"EFECTIVO","valor":1006}]}
                """.formatted(primero, segundo, primero))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1006))
                .andExpect(jsonPath("$.ivaTotal").value(160))
                .andExpect(jsonPath("$.detalle[?(@.precioUnitario == 3)].iva", contains(0, 0)));

        assertThat(stock(primero)).isEqualTo(3);
        assertThat(stock(segundo)).isEqualTo(2);
        for (long productoId : new long[] {primero, segundo}) {
            api.perform(get("/api/inventario/productos/{id}/kardex", productoId).session(admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].tipo").value("SALIDA_VENTA"))
                    .andExpect(jsonPath("$[0].cantidad").value(productoId == primero ? 2 : 1))
                    .andExpect(jsonPath("$[0].stockResultante").value(productoId == primero ? 3 : 2));
        }
    }

    @Test
    void reportesDeVentaExcluyenLaAnulacionYElStockSeDevuelve_RN38() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long producto = crearProducto(5);
        abrirCaja(admin);
        confirmar(admin, venta(producto, 1, 1_000)).andExpect(status().isOk());
        confirmar(admin, venta(producto, 2, 2_000)).andExpect(status().isOk());
        long anulada = jdbc.sql("SELECT id FROM ventas WHERE consecutivo = 2").query(Long.class).single();
        anular(admin, anulada).andExpect(status().isOk());
        assertThat(stock(producto)).isEqualTo(4);

        LocalDate hoy = LocalDate.now();
        api.perform(get("/api/reporte/ventas-periodo").session(admin)
                        .param("desde", hoy.minusDays(1).toString()).param("hasta", hoy.plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.periodos.length()").value(1))
                .andExpect(jsonPath("$.periodos[0].numero_ventas").value(1))
                .andExpect(jsonPath("$.periodos[0].total").value(1000))
                .andExpect(jsonPath("$.pagos[0].valor").value(1000));
        api.perform(get("/api/reporte/productos-mas-vendidos").session(admin)
                        .param("desde", hoy.minusDays(1).toString()).param("hasta", hoy.plusDays(1).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].unidades").value(1))
                .andExpect(jsonPath("$[0].valor").value(1000));
    }

    @Test
    void stockBajoIncluyeSoloActivosEnElMinimoOInferior_RN25_RN26() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        crearCategoria();
        productoDeReporte("2000000000008", "Agotado", 0, 2, true);
        productoDeReporte("2000000000015", "Mínimo propio", 3, 3, true);
        productoDeReporte("2000000000022", "Mínimo por defecto", 5, null, true);
        productoDeReporte("2000000000039", "Stock normal", 6, null, true);
        productoDeReporte("2000000000046", "Inactivo", 0, 5, false);

        api.perform(get("/api/reporte/stock-bajo").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].codigo_barras",
                        contains("2000000000008", "2000000000015", "2000000000022")))
                .andExpect(jsonPath("$[1].stock_minimo").value(3))
                .andExpect(jsonPath("$[2].stock_minimo").value(5));
    }

    @Test
    void porAgotarseCoincideConDiasDeInventarioCalculadosAMano_RN26_RN27() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        crearCategoria();
        long cuatroDias = productoDeReporte("2000000000008", "Cuatro días", 68, 5, true);
        long cincoDias = productoDeReporte("2000000000015", "Cinco días", 42, 5, true);
        long sieteDias = productoDeReporte("2000000000022", "En el umbral", 37, 5, true);
        long inactivo = productoDeReporte("2000000000039", "Inactivo", 42, 5, true);
        productoDeReporte("2000000000046", "Sin ventas", 6, 5, true);
        abrirCaja(admin);
        confirmar(admin, venta(cuatroDias, 60, 60_000)).andExpect(status().isOk());
        confirmar(admin, venta(cincoDias, 36, 36_000)).andExpect(status().isOk());
        confirmar(admin, venta(sieteDias, 30, 30_000)).andExpect(status().isOk());
        confirmar(admin, venta(inactivo, 36, 36_000)).andExpect(status().isOk());
        jdbc.sql("UPDATE productos SET activo = false WHERE id = ?").param(inactivo).update();

        // 8 / (60 / 30) = 4, 6 / (36 / 30) = 5 y 7 / (30 / 30) = 7, justo en el umbral.
        api.perform(get("/api/reporte/por-agotarse").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].codigo_barras",
                        contains("2000000000008", "2000000000015")))
                .andExpect(jsonPath("$[0].promedio_diario").value(2))
                .andExpect(jsonPath("$[0].dias_inventario").value(4))
                .andExpect(jsonPath("$[1].promedio_diario").value(1.2))
                .andExpect(jsonPath("$[1].dias_inventario").value(5));
    }

    @Test
    void tirillaYExportacionesPresentanImportesEnPesosColombianos_RN03() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long producto = crearProducto(2);
        jdbc.sql("UPDATE productos SET precio_venta = 12500, tarifa_iva = '0' WHERE id = ?")
                .param(producto).update();
        abrirCaja(admin);
        confirmar(admin, venta(producto, 1, 15_000)).andExpect(status().isOk());
        long ventaId = jdbc.sql("SELECT id FROM ventas").query(Long.class).single();

        api.perform(get("/api/venta/{id}/tirilla", ventaId).session(admin)).andExpect(status().isOk())
                .andExpect(content().string(containsString("Cuaderno x1 $ 12.500")))
                .andExpect(content().string(containsString("Subtotal: $ 12.500")))
                .andExpect(content().string(containsString("Descuento: $ 0")))
                .andExpect(content().string(containsString("IVA: $ 0")))
                .andExpect(content().string(containsString("TOTAL: $ 12.500")))
                .andExpect(content().string(containsString("Cambio: $ 2.500")))
                .andExpect(content().string(containsString("EFECTIVO: $ 15.000")));

        byte[] excel = exportarProductosVendidos(admin, "excel");
        try (var libro = WorkbookFactory.create(new ByteArrayInputStream(excel))) {
            var hoja = libro.getSheetAt(0);
            assertThat(hoja.getRow(0).getCell(3).getStringCellValue()).isEqualTo("unidades");
            assertThat(hoja.getRow(1).getCell(3).getStringCellValue()).isEqualTo("1");
            assertThat(hoja.getRow(0).getCell(4).getStringCellValue()).isEqualTo("valor");
            assertThat(hoja.getRow(1).getCell(4).getStringCellValue()).isEqualTo("$ 12.500");
        }
        try (var pdf = new PdfReader(exportarProductosVendidos(admin, "pdf"))) {
            assertThat(new PdfTextExtractor(pdf).getTextFromPage(1)).contains("$ 12.500");
        }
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
    void aperturaConcurrenteYCancelacionDejanUnaSolaSesionEditable_RN46() throws Exception {
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long productoId = crearProducto(10);
        var inicio = new CyclicBarrier(2);
        try (var ejecutor = Executors.newFixedThreadPool(2)) {
            var primera = ejecutor.submit(() -> {
                inicio.await(10, TimeUnit.SECONDS);
                return abrirConteo(bodega).andReturn().getResponse().getStatus();
            });
            var segunda = ejecutor.submit(() -> {
                inicio.await(10, TimeUnit.SECONDS);
                return abrirConteo(admin).andReturn().getResponse().getStatus();
            });
            assertThat(List.of(primera.get(20, TimeUnit.SECONDS), segunda.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 400);
        }
        long sesionId = jdbc.sql("SELECT id FROM conteo_sesion WHERE estado = 'ABIERTA'").query(Long.class).single();
        capturarConteo(bodega, sesionId, productoId, 8).andExpect(status().isOk());
        cerrarConteo(admin, sesionId, "cancelar").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(jsonPath("$.detalles.length()").value(1));
        api.perform(get(SESIONES_CONTEO + "/abierta").session(admin)).andExpect(status().isNotFound());
        capturarConteo(bodega, sesionId, productoId, 9).andExpect(status().isBadRequest());
        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isBadRequest());
        cerrarConteo(admin, sesionId, "cancelar").andExpect(status().isBadRequest());
        assertThat(stock(productoId)).isEqualTo(10);
        abrirConteo(admin).andExpect(status().isCreated());
        assertThat(entero("SELECT count(*) FROM conteo_sesion WHERE estado = 'ABIERTA'")).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"8, -2, 5", "10, 0, 7", "12, 2, 9"})
    void ventaDuranteConteoConservaSuDescuentoDeStock_RN46(int contado, int diferencia, int saldoFinal)
            throws Exception {
        var bodega = iniciarSesion("bodega", Rol.BODEGUERO);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long productoId = crearProducto(10);
        long sesionId = crearConteo(bodega);

        capturarConteo(bodega, sesionId, productoId, contado).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockAlContar").value(10))
                .andExpect(jsonPath("$.diferencia").value(diferencia));
        bodega.invalidate();
        abrirCaja(cajero);
        confirmar(cajero, venta(productoId, 3, 3_000)).andExpect(status().isOk());
        assertThat(stock(productoId)).isEqualTo(7);

        api.perform(get(SESIONES_CONTEO + "/abierta").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(sesionId))
                .andExpect(jsonPath("$.detalles[0].stockAlContar").value(10))
                .andExpect(jsonPath("$.detalles[0].diferencia").value(diferencia));
        int cantidadAjustes = diferencia == 0 ? 0 : 1;
        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isOk())
                .andExpect(jsonPath("$.ajustesAplicados").value(cantidadAjustes));
        assertThat(stock(productoId)).isEqualTo(saldoFinal);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo LIKE 'AJUSTE_%'"))
                .isEqualTo(cantidadAjustes);
        if (cantidadAjustes > 0) {
            assertThat(entero("""
                    SELECT count(*) FROM movimientos_inventario
                    WHERE tipo = '%s' AND cantidad = %d AND stock_resultante = %d AND motivo = 'conteo físico'
                    """.formatted(diferencia > 0 ? "AJUSTE_POSITIVO" : "AJUSTE_NEGATIVO",
                    Math.abs(diferencia), saldoFinal))).isEqualTo(1);
        }
        api.perform(get(SESIONES_CONTEO + "/{id}", sesionId).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("APLICADA"))
                .andExpect(jsonPath("$.aplicadoPor").isNumber());
        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isBadRequest());
        capturarConteo(admin, sesionId, productoId, contado).andExpect(status().isBadRequest());
        assertThat(stock(productoId)).isEqualTo(saldoFinal);
    }

    @Test
    void capturaDuranteMovimientoYAplicacionPuedeReintentarse_RN46() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long productoId = crearProducto(10);
        long sesionId = crearConteo(admin);
        try (var ejecutor = Executors.newSingleThreadExecutor();
             var bloqueo = bloquearFila("SELECT id FROM productos WHERE id = ? FOR NO KEY UPDATE", productoId)) {
            ejecutor.submit(() -> capturarConteo(admin, sesionId, productoId, 12))
                    .get(10, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.stockAlContar").value(10));
            ejecutor.submit(() -> cerrarConteo(admin, sesionId, "aplicar"))
                    .get(10, TimeUnit.SECONDS).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.mensaje", containsString("movimiento de inventario en curso")));
            bloqueo.rollback();
        }
        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isOk());
        assertThat(stock(productoId)).isEqualTo(12);
    }

    @Test
    void ventaQueDejaSaldoInsuficienteRevierteTodosLosAjustes_RN19_RN46() throws Exception {
        var admin = iniciarSesion("admin", Rol.ADMIN);
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long primero = crearProducto(10);
        long segundo = jdbc.sql("""
                INSERT INTO productos (codigo_barras, nombre, categoria_id, unidad, tarifa_iva, precio_venta, stock, costo)
                SELECT '2000000000015', 'Lápiz', categoria_id, unidad, tarifa_iva, precio_venta, stock, costo
                FROM productos WHERE id = ? RETURNING id
                """).param(primero).query(Long.class).single();
        long sesionId = crearConteo(admin);
        capturarConteo(admin, sesionId, primero, 12).andExpect(status().isOk());
        capturarConteo(admin, sesionId, segundo, 2).andExpect(status().isOk());
        abrirCaja(cajero);
        confirmar(cajero, venta(segundo, 3, 3_000)).andExpect(status().isOk());

        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("Stock insuficiente")));
        assertThat(stock(primero)).isEqualTo(10);
        assertThat(stock(segundo)).isEqualTo(7);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo LIKE 'AJUSTE_%'")).isZero();
        api.perform(get(SESIONES_CONTEO + "/abierta").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.detalles.length()").value(2));

        capturarConteo(admin, sesionId, segundo, 5).andExpect(status().isOk())
                .andExpect(jsonPath("$.stockAlContar").value(7))
                .andExpect(jsonPath("$.diferencia").value(-2));
        cerrarConteo(admin, sesionId, "aplicar").andExpect(status().isOk())
                .andExpect(jsonPath("$.ajustesAplicados").value(2));
        assertThat(stock(primero)).isEqualTo(12);
        assertThat(stock(segundo)).isEqualTo(5);
    }

    @Test
    void cajaCerradaRechazaLaAnulacionSinCambiarLaVentaNiElStock_RN47() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long producto = crearProducto(1);
        abrirCaja(cajero);
        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk());
        long ventaId = jdbc.sql("SELECT id FROM ventas").query(Long.class).single();
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        cerrarCaja(cajero, cajaId, 11_000).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADA"));

        anular(admin, ventaId).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("caja ya esta cerrada")));

        assertThat(entero("SELECT count(*) FROM ventas WHERE estado = 'CONFIRMADA' AND motivo_anulacion IS NULL"))
                .isEqualTo(1);
        assertThat(stock(producto)).isZero();
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo = 'DEVOLUCION_VENTA'")).isZero();
        assertThat(entero("SELECT count(*) FROM auditoria WHERE accion = 'ANULAR_VENTA'")).isZero();
    }

    @Test
    void efectivoEsperadoExcluyeElPagoYElCambioDeLaVentaAnulada_RN41_RN47() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        var admin = iniciarSesion("admin", Rol.ADMIN);
        long producto = crearProducto(3);
        abrirCaja(cajero);
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        confirmar(cajero, venta(producto, 1, 1_500)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cambio").value(500));
        confirmar(cajero, venta(producto, 2, 3_500)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cambio").value(1_500));
        long ventaId = jdbc.sql("SELECT id FROM ventas WHERE consecutivo = 2").query(Long.class).single();
        anular(admin, ventaId).andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("ANULADA"));

        // La base es 10.000 y el único ingreso neto es 1.000 de la venta confirmada.
        cerrarCaja(cajero, cajaId, 10_900).andExpect(status().isOk())
                .andExpect(jsonPath("$.diferencia").value(-100));
        assertThat(entero("SELECT efectivo_contado - diferencia FROM cajas")).isEqualTo(11_000);
    }

    @Test
    void cajaCerradaRechazaLaConfirmacion_RN42() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long producto = crearProducto(1);
        abrirCaja(cajero);
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        cerrarCaja(cajero, cajaId, 10_000).andExpect(status().isOk());

        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isBadRequest());
        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
    }

    @Test
    void cierreSimultaneoIncluyeElCobroQueEmpezoPrimero_RN41_RN42() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        abrirCaja(cajero);
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        long producto = crearProducto(1);

        // Detiene el cobro después de que haya leído la caja abierta.
        try (var ejecutor = Executors.newFixedThreadPool(2);
             var bloqueo = bloquearFila("SELECT ultimo FROM consecutivos WHERE nombre = ? FOR UPDATE", "VENTA")) {
            var cobro = ejecutor.submit(() -> confirmar(cajero, venta(producto, 1, 1_000)));
            esperarBloqueos(1, null);
            var cierre = ejecutor.submit(() -> cerrarCaja(cajero, cajaId, 11_000));
            esperarBloqueos(2, cierre);
            bloqueo.rollback();

            cobro.get(20, TimeUnit.SECONDS).andExpect(status().isOk());
            cierre.get(20, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("CERRADA"))
                    .andExpect(jsonPath("$.diferencia").value(0));
        }

        assertThat(entero("SELECT diferencia FROM cajas")).isZero();
        assertThat(entero("SELECT count(*) FROM ventas WHERE estado = 'CONFIRMADA'")).isEqualTo(1);
        assertThat(stock(producto)).isZero();
    }

    @Test
    void cobroSimultaneoSeRechazaSiElCierreEmpezoPrimero_RN41_RN42() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        abrirCaja(cajero);
        long cajaId = jdbc.sql("SELECT id FROM cajas").query(Long.class).single();
        long usuarioId = jdbc.sql("SELECT id FROM usuarios").query(Long.class).single();
        long producto = crearProducto(1);

        // Detiene el cierre al registrar la auditoría, antes de confirmar la transacción.
        try (var ejecutor = Executors.newFixedThreadPool(2);
             var bloqueo = bloquearFila("SELECT id FROM usuarios WHERE id = ? FOR UPDATE", usuarioId)) {
            var cierre = ejecutor.submit(() -> cerrarCaja(cajero, cajaId, 10_000));
            esperarBloqueos(1, null);
            var cobro = ejecutor.submit(() -> confirmar(cajero, venta(cajaId, producto, 1, 1_000)));
            esperarBloqueos(2, null);
            bloqueo.rollback();

            cierre.get(20, TimeUnit.SECONDS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.diferencia").value(0));
            cobro.get(20, TimeUnit.SECONDS).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.mensaje", containsString("caja esta cerrada")));
        }

        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isZero();
        assertThat(entero("SELECT count(*) FROM pagos_venta")).isZero();
        assertThat(entero("SELECT ultimo FROM consecutivos WHERE nombre = 'VENTA'")).isZero();
    }

    @Test
    void dobleAperturaDejaUnaSolaCajaAbierta_RN42() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        long usuarioId = jdbc.sql("SELECT id FROM usuarios").query(Long.class).single();

        // Fuerza a ambas solicitudes a coincidir sobre la fila del cajero.
        try (var ejecutor = Executors.newFixedThreadPool(2);
             var bloqueo = bloquearFila("SELECT id FROM usuarios WHERE id = ? FOR UPDATE", usuarioId)) {
            var primera = ejecutor.submit(() -> solicitarApertura(cajero));
            var segunda = ejecutor.submit(() -> solicitarApertura(cajero));
            esperarBloqueos(2, null);
            bloqueo.rollback();

            verificarUnaSolicitudRechazada(primera, segunda, "ya tiene una caja abierta");
        }

        assertThat(entero("SELECT count(*) FROM cajas WHERE estado = 'ABIERTA'")).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM auditoria WHERE accion = 'ABRIR_CAJA'")).isEqualTo(1);
    }

    @Test
    void dobleAnulacionDevuelveStockUnaSolaVez_RN38() throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        var adminA = iniciarSesion("admin_a", Rol.ADMIN);
        var adminB = iniciarSesion("admin_b", Rol.ADMIN);
        abrirCaja(cajero);
        long producto = crearProducto(1);
        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk());
        long ventaId = jdbc.sql("SELECT id FROM ventas").query(Long.class).single();

        // La primera anulación queda en pausa antes de poder devolver el stock.
        try (var ejecutor = Executors.newFixedThreadPool(2);
             var bloqueo = bloquearFila("SELECT id FROM productos WHERE id = ? FOR UPDATE", producto)) {
            var primera = ejecutor.submit(() -> anular(adminA, ventaId));
            esperarBloqueos(1, null);
            var segunda = ejecutor.submit(() -> anular(adminB, ventaId));
            esperarBloqueos(2, null);
            bloqueo.rollback();

            verificarUnaSolicitudRechazada(primera, segunda, "ya esta anulada");
        }

        assertThat(stock(producto)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas WHERE estado = 'ANULADA'")).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario WHERE tipo = 'DEVOLUCION_VENTA'"))
                .isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM auditoria WHERE accion = 'ANULAR_VENTA'")).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"0, 1", "2, 3", "5, 6"})
    void revierteLaVentaYReutilizaElSiguienteConsecutivo_RN31_RN37(int ventasPrevias, int siguiente) throws Exception {
        var cajero = iniciarSesion("caja", Rol.CAJERO);
        abrirCaja(cajero);
        long producto = crearProducto(ventasPrevias + 1);
        long insuficiente = productoDeReporte("2000000000015", "Lápiz", 1, 0, true);
        for (int numero = 1; numero <= ventasPrevias; numero++) {
            confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.consecutivo").value(numero));
        }

        // El segundo producto falla en el descuento agrupado, después de descontar el primero.
        String solicitud = """
                {"items":[{"productoId":%d,"cantidad":1},{"productoId":%d,"cantidad":1},{"productoId":%d,"cantidad":1}],
                 "pagos":[{"medio":"EFECTIVO","valor":3000}]}
                """.formatted(producto, insuficiente, insuficiente);

        confirmar(cajero, solicitud).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("Disponible: 1, solicitado: 2")));

        assertThat(stock(producto)).isEqualTo(1);
        assertThat(stock(insuficiente)).isEqualTo(1);
        assertThat(entero("SELECT count(*) FROM ventas")).isEqualTo(ventasPrevias);
        assertThat(entero("SELECT count(*) FROM detalle_venta")).isEqualTo(ventasPrevias);
        assertThat(entero("SELECT count(*) FROM pagos_venta")).isEqualTo(ventasPrevias);
        assertThat(entero("SELECT count(*) FROM movimientos_inventario")).isEqualTo(ventasPrevias);
        assertThat(entero("SELECT count(*) FROM auditoria WHERE accion IN ('DESCONTAR_STOCK', 'CONFIRMAR_VENTA')"))
                .isEqualTo(ventasPrevias * 2);
        assertThat(entero("SELECT ultimo FROM consecutivos WHERE nombre = 'VENTA'")).isEqualTo(ventasPrevias);

        confirmar(cajero, venta(producto, 1, 1_000)).andExpect(status().isOk())
                .andExpect(jsonPath("$.consecutivo").value(siguiente));
        assertThat(jdbc.sql("SELECT consecutivo FROM ventas ORDER BY consecutivo").query(Integer.class).list())
                .containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, siguiente).boxed().toList());
    }

    private MockHttpSession iniciarSesion(String usuario, Rol rol) throws Exception {
        crearUsuario(usuario, rol);
        var sesion = api.perform(post("/api/auth/login").with(CajaVentasIT::conTokenCsrf)
                        .contentType(MediaType.APPLICATION_JSON).content(credenciales(usuario)))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        assertThat(sesion).isInstanceOf(MockHttpSession.class);
        api.perform(get("/api/auth/sesion").session((MockHttpSession) sesion))
                .andExpect(status().isOk()).andExpect(authenticated().withRoles(rol.name()))
                .andExpect(jsonPath("$.rol").value(rol.name()));
        return (MockHttpSession) sesion;
    }

    private String credenciales(String usuario) {
        return "{\"usuario\":\"%s\",\"clave\":\"%s\"}".formatted(usuario, CLAVE_PRUEBA);
    }

    private static MockHttpServletRequest conTokenCsrf(MockHttpServletRequest solicitud) {
        String token = UUID.randomUUID().toString();
        solicitud.setCookies(new Cookie("XSRF-TOKEN", token));
        solicitud.addHeader("X-XSRF-TOKEN", token);
        return solicitud;
    }

    private void crearUsuario(String usuario, Rol rol) {
        jdbc.sql("INSERT INTO usuarios (usuario, nombre, rol, clave) VALUES (?, ?, ?, ?)")
                .params(usuario, usuario, rol.name(), codificador.encode(CLAVE_PRUEBA)).update();
    }

    private List<String> columnasExportadas(MockHttpSession sesion) throws Exception {
        byte[] archivo = api.perform(get("/api/reporte/exportar").param("reporte", "productos-sin-movimiento")
                        .session(sesion)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var libro = WorkbookFactory.create(new ByteArrayInputStream(archivo))) {
            var columnas = new ArrayList<String>();
            libro.getSheetAt(0).getRow(0).forEach(celda -> columnas.add(celda.getStringCellValue()));
            return columnas;
        }
    }

    private void abrirCaja(MockHttpSession sesion) throws Exception {
        solicitarApertura(sesion).andExpect(status().isOk());
    }

    private ResultActions solicitarApertura(MockHttpSession sesion) throws Exception {
        return api.perform(post("/api/caja/abrir").with(CajaVentasIT::conTokenCsrf).session(sesion)
                .contentType(MediaType.APPLICATION_JSON).content(APERTURA));
    }

    private ResultActions abrirConteo(MockHttpSession sesion) throws Exception {
        return api.perform(post(SESIONES_CONTEO).with(CajaVentasIT::conTokenCsrf).session(sesion));
    }

    private long crearConteo(MockHttpSession sesion) throws Exception {
        abrirConteo(sesion).andExpect(status().isCreated());
        return jdbc.sql("SELECT id FROM conteo_sesion WHERE estado = 'ABIERTA'").query(Long.class).single();
    }

    private ResultActions capturarConteo(MockHttpSession sesion, long id, long productoId, int cantidad) throws Exception {
        return api.perform(post(SESIONES_CONTEO + "/{id}/productos/{productoId}", id, productoId)
                .with(CajaVentasIT::conTokenCsrf).session(sesion).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cantidadContada\":%d}".formatted(cantidad)));
    }

    private ResultActions cerrarConteo(MockHttpSession sesion, long id, String operacion) throws Exception {
        return api.perform(post(SESIONES_CONTEO + "/{id}/" + operacion, id)
                .with(CajaVentasIT::conTokenCsrf).session(sesion));
    }

    private ResultActions cerrarCaja(MockHttpSession sesion, long cajaId, int efectivoContado) throws Exception {
        return api.perform(post("/api/caja/{id}/cerrar", cajaId).with(CajaVentasIT::conTokenCsrf).session(sesion)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"efectivoContado\":%d}".formatted(efectivoContado)));
    }

    private Connection bloquearFila(String consulta, Object valor) throws SQLException {
        var conexion = datos.getConnection();
        try {
            conexion.setAutoCommit(false);
            try (var sentencia = conexion.prepareStatement(consulta)) {
                sentencia.setObject(1, valor);
                try (var filas = sentencia.executeQuery()) {
                    if (!filas.next()) {
                        throw new SQLException("No se encontró la fila que coordina la prueba de concurrencia.");
                    }
                }
            }
            return conexion;
        } catch (SQLException e) {
            conexion.close();
            throw e;
        }
    }

    private void esperarBloqueos(int cantidad, Future<?> solicitudQuePuedeTerminar) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        do {
            if ((solicitudQuePuedeTerminar != null && solicitudQuePuedeTerminar.isDone())
                    || entero("""
                            SELECT count(*) FROM pg_stat_activity
                            WHERE datname = current_database() AND wait_event_type = 'Lock'
                            """) >= cantidad) {
                return;
            }
            Thread.sleep(20);
        } while (System.nanoTime() < limite);
        throw new AssertionError("Se esperaban " + cantidad + " solicitudes bloqueadas en PostgreSQL.");
    }

    private void verificarUnaSolicitudRechazada(Future<ResultActions> primera, Future<ResultActions> segunda,
                                               String motivo) throws Exception {
        var respuestaA = primera.get(20, TimeUnit.SECONDS);
        var respuestaB = segunda.get(20, TimeUnit.SECONDS);
        int estadoA = respuestaA.andReturn().getResponse().getStatus();
        int estadoB = respuestaB.andReturn().getResponse().getStatus();
        assertThat(new int[] {estadoA, estadoB}).containsExactlyInAnyOrder(200, 400);
        var rechazada = estadoA == 400 ? respuestaA : respuestaB;
        rechazada.andExpect(jsonPath("$.mensaje", containsString(motivo)));
    }

    private ResultActions confirmar(MockHttpSession sesion, String solicitud) throws Exception {
        return api.perform(post("/api/venta").with(CajaVentasIT::conTokenCsrf).session(sesion)
                .contentType(MediaType.APPLICATION_JSON).content(solicitud));
    }

    private ResultActions anular(MockHttpSession sesion, long ventaId) throws Exception {
        return api.perform(post("/api/venta/{id}/anular", ventaId).with(CajaVentasIT::conTokenCsrf).session(sesion)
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
                INSERT INTO productos (codigo_barras, nombre, categoria_id, unidad, tarifa_iva, precio_venta, stock, costo)
                SELECT '2000000000008', 'Cuaderno', id, 'UNIDAD', '19', 1000, ?, 600 FROM categoria RETURNING id
                """).param(stock).query(Long.class).single();
    }

    private long crearCategoria() {
        return jdbc.sql("INSERT INTO categorias (nombre) VALUES ('Papelería') RETURNING id").query(Long.class).single();
    }

    private long productoDeReporte(String codigo, String nombre, int stock, Integer minimo, boolean activo) {
        return jdbc.sql("""
                INSERT INTO productos (codigo_barras, nombre, categoria_id, unidad, tarifa_iva, precio_venta,
                                       stock, costo, stock_minimo, activo)
                VALUES (?, ?, (SELECT id FROM categorias), 'UNIDAD', '19', 1000, ?, 600, ?, ?) RETURNING id
                """).param(codigo).param(nombre).param(stock).param(minimo).param(activo).query(Long.class).single();
    }

    private byte[] exportarProductosVendidos(MockHttpSession sesion, String formato) throws Exception {
        LocalDate hoy = LocalDate.now();
        return api.perform(get("/api/reporte/exportar").session(sesion).param("reporte", "productos-mas-vendidos")
                        .param("formato", formato)
                        .param("desde", hoy.minusDays(1).toString()).param("hasta", hoy.plusDays(1).toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
    }

    private long crearProveedorCompra() {
        return jdbc.sql("INSERT INTO proveedores (razon_social, nit) VALUES ('Proveedor', '123') RETURNING id")
                .query(Long.class).single();
    }

    private ResultActions darDeAlta(MockHttpSession sesion, long categoriaId, String codigo, String unidad,
                                    Integer stockInicial) throws Exception {
        return darDeAlta(sesion, categoriaId, codigo, unidad, stockInicial, 1000);
    }

    private ResultActions darDeAlta(MockHttpSession sesion, long categoriaId, String codigo, String unidad,
                                    Integer stockInicial, Integer precio) throws Exception {
        return api.perform(post("/api/producto").with(CajaVentasIT::conTokenCsrf).session(sesion).contentType(MediaType.APPLICATION_JSON).content("""
                {"nombre":"Cuaderno","codigoBarras":"%s","categoriaId":%d,"unidad":"%s","tarifaIva":"19",
                 "precioVenta":%s,"stockInicial":%s}
                """.formatted(codigo, categoriaId, unidad, precio, stockInicial)));
    }

    private ResultActions registrarCompra(MockHttpSession sesion, long proveedorId, String factura,
                                           String... lineas) throws Exception {
        return api.perform(post("/api/inventario/compras").with(CajaVentasIT::conTokenCsrf).session(sesion).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"proveedorId":%d,"numeroFactura":"%s","detalle":[%s]}
                        """.formatted(proveedorId, factura, String.join(",", lineas))));
    }

    private static String lineaCompra(long productoId, int cantidad, int costoUnitario) {
        return """
                {"productoId":%d,"cantidad":%d,"costoUnitario":%d}
                """.formatted(productoId, cantidad, costoUnitario);
    }

    private List<Integer> saldosDeCompras(long productoId) {
        return jdbc.sql("""
                SELECT stock_resultante FROM movimientos_inventario
                WHERE tipo = 'ENTRADA_COMPRA' AND producto_id = ? ORDER BY id
                """).param(productoId).query(Integer.class).list();
    }

    private int stock(long productoId) {
        return jdbc.sql("SELECT stock FROM productos WHERE id = ?").param(productoId).query(Integer.class).single();
    }

    private int entero(String consulta) {
        return jdbc.sql(consulta).query(Integer.class).single();
    }

    private static String venta(long productoId, int cantidad, int pago) {
        return venta(null, productoId, cantidad, pago);
    }

    private static String venta(Long cajaId, long productoId, int cantidad, int pago) {
        return """
                {"cajaId":%s,"items":[{"productoId":%d,"cantidad":%d}],"pagos":[{"medio":"EFECTIVO","valor":%d}]}
                """.formatted(cajaId, productoId, cantidad, pago);
    }

    private static String ventaConDescuento(long productoId, int global, int linea, String autorizacion) {
        return """
                {"items":[{"productoId":%d,"cantidad":1,"descuento":%d}],"descuentoTotal":%d,
                 "pagos":[{"medio":"EFECTIVO","valor":1000}]%s}
                """.formatted(productoId, linea, global, autorizacion);
    }

    private static String autorizacion(String usuario, String clave) {
        return ",\"autorizacionDescuento\":{\"usuario\":\"%s\",\"clave\":\"%s\"}".formatted(usuario, clave);
    }
}
