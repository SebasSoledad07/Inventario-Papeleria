package com.soledad.inventariopapeleria.unitarias.usuario;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soledad.inventariopapeleria.usuario.api.AuthController;
import com.soledad.inventariopapeleria.usuario.seguridad.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifica el contrato HTTP de RN-49 en el perfil de producción. */
@WebMvcTest(controllers = AuthController.class, properties = "CORS_ORIGENES=https://app.papeleria.co")
@Import(SecurityConfig.class)
@ActiveProfiles("prod")
class SeguridadApiTest {

    private static final String ORIGEN_PERMITIDO = "https://app.papeleria.co";

    @Autowired
    private MockMvc api;

    @MockitoBean
    private AuthenticationManager autenticacion;

    @Test
    void emiteCookieCsrfLegibleYSeguraYExponeLaCabecera_RN49() throws Exception {
        var respuesta = api.perform(get("/api/auth/csrf").header(HttpHeaders.ORIGIN, ORIGEN_PERMITIDO))
                .andExpect(status().isNoContent())
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andExpect(cookie().secure("XSRF-TOKEN", true))
                .andExpect(cookie().sameSite("XSRF-TOKEN", "Lax"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEN_PERMITIDO))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, "X-XSRF-TOKEN"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andReturn().getResponse();
        api.perform(post("/api/auth/logout")
                        .cookie(respuesta.getCookie("XSRF-TOKEN"))
                        .header("X-XSRF-TOKEN", respuesta.getHeader("X-XSRF-TOKEN")))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("XSRF-TOKEN", 0));
    }

    @Test
    void rechazaPostSinTokenCsrf_RN49() throws Exception {
        api.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.ruta").value("/api/auth/login"));
    }

    @Test
    void soloPermitePreflightDesdeOrigenConfigurado_RN49() throws Exception {
        api.perform(options("/api/auth/login").header(HttpHeaders.ORIGIN, ORIGEN_PERMITIDO)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type,x-xsrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGEN_PERMITIDO))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
        api.perform(options("/api/auth/login").header(HttpHeaders.ORIGIN, "https://otro-sitio.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void bloqueaSwaggerYOpenApiInclusoConSesionEnProd_RN49() throws Exception {
        for (String ruta : new String[] {"/swagger-ui.html", "/swagger-ui/index.html", "/v3/api-docs", "/v3/api-docs.yaml"}) {
            api.perform(get(ruta)).andExpect(status().isForbidden());
        }
    }
}
