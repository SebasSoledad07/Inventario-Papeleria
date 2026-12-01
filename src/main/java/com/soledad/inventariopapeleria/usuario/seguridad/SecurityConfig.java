package com.soledad.inventariopapeleria.usuario.seguridad;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.SessionManagementConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Seguridad de la aplicacion (RF-43). El frontend es estatico y consume una
 * API JSON con sesiones HTTP, por eso los errores de autenticacion se
 * devuelven como JSON en lugar de redirigir.
 */
@Configuration
public class SecurityConfig {

    /** Cabecera que el cliente envía con el token CSRF (RN-49). */
    public static final String CABECERA_CSRF = "X-XSRF-TOKEN";

    // RN-43: las claves se cifran con BCrypt
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuracion) throws Exception {
        return configuracion.getAuthenticationManager();
    }

    /** Persiste el token CSRF en una cookie legible por el frontend (RN-49). */
    @Bean
    public CookieCsrfTokenRepository csrfTokenRepository(
            @Value("${server.servlet.session.cookie.secure:false}") boolean cookieSegura) {
        var tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookieCustomizer(cookie -> {
            cookie.sameSite("Lax");
            if (cookieSegura) {
                cookie.secure(true);
            }
        });
        return tokens;
    }

    /** Permite solicitudes de navegador con credenciales desde los orígenes configurados (RN-49). */
    @Bean
    public UrlBasedCorsConfigurationSource corsConfigurationSource(@Value("${CORS_ORIGENES:}") String origenes) {
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(Arrays.stream(origenes.split(","))
                .map(String::trim)
                .filter(origen -> !origen.isEmpty())
                .toList());
        cors.setAllowCredentials(true);
        cors.validateAllowCredentials();
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Content-Type", CABECERA_CSRF));
        cors.setExposedHeaders(List.of(CABECERA_CSRF));
        var rutas = new UrlBasedCorsConfigurationSource();
        rutas.registerCorsConfiguration("/api/**", cors);
        return rutas;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   SecurityContextRepository securityContextRepository,
                                                   CookieCsrfTokenRepository tokens,
                                                   UrlBasedCorsConfigurationSource cors,
                                                   Environment ambiente) throws Exception {
        var solicitudCsrf = new CsrfTokenRequestAttributeHandler() {
            @Override
            public String resolveCsrfTokenValue(HttpServletRequest solicitud, CsrfToken token) {
                return solicitud.getHeader(token.getHeaderName());
            }
        };
        http
                .csrf(csrf -> csrf.csrfTokenRepository(tokens).csrfTokenRequestHandler(solicitudCsrf))
                .cors(config -> config.configurationSource(cors))
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
                .sessionManagement(SecurityConfig::sesiones)
                .authorizeHttpRequests(auth -> {
                    var swagger = auth.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml");
                    if (ambiente.matchesProfiles("dev & !prod")) {
                        swagger.permitAll();
                    } else {
                        swagger.denyAll();
                    }
                    auth
                        .requestMatchers("/", "/index.html", "/login.html", "/favicon.ico", "/error").permitAll()
                        .requestMatchers("/css/**", "/js/**", "/sonidos/**", "/images/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .requestMatchers("/api/auth/login", "/api/auth/logout").permitAll()
                        .requestMatchers("/api/usuario/**").hasRole("ADMIN")
                        .requestMatchers("/api/configuracion/**").hasRole("ADMIN")
                        .requestMatchers("/api/auditoria/**").hasRole("ADMIN")
                        // Categorias: solo ADMIN las administra (RF-08)
                        .requestMatchers(HttpMethod.POST, "/api/categoria/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/categoria/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/categoria/**").hasRole("ADMIN")
                        // Productos y proveedores: ADMIN y BODEGUERO crean, editan e inactivan
                        .requestMatchers("/api/producto/inactivos").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/producto/*/precio", "/api/producto/*/activar")
                        .hasRole("ADMIN") // RN-44, RN-48
                        .requestMatchers(HttpMethod.POST, "/api/producto/**", "/api/proveedor/**").hasAnyRole("ADMIN", "BODEGUERO")
                        .requestMatchers(HttpMethod.PUT, "/api/producto/**", "/api/proveedor/**").hasAnyRole("ADMIN", "BODEGUERO")
                        .requestMatchers(HttpMethod.DELETE, "/api/proveedor/**").hasAnyRole("ADMIN", "BODEGUERO")
                        // Inventario: entradas, ajustes, conteo y kardex solo ADMIN y BODEGUERO
                        .requestMatchers("/api/inventario/**").hasAnyRole("ADMIN", "BODEGUERO")
                        // Caja y ventas: solo ADMIN y CAJERO
                        .requestMatchers("/api/caja/**", "/api/venta/**").hasAnyRole("ADMIN", "CAJERO")
                        // Clientes: ADMIN y CAJERO
                        .requestMatchers("/api/cliente/**").hasAnyRole("ADMIN", "CAJERO")
                        // Reportes de costos y utilidad solo ADMIN (RN-44)
                        .requestMatchers("/api/reporte/utilidad-periodo", "/api/reporte/utilidad-categoria",
                                "/api/reporte/utilidad-producto", "/api/reporte/valor-inventario").hasRole("ADMIN")
                        .anyRequest().authenticated();
                })
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
                        .accessDeniedHandler(SecurityConfig::denegado));
        return http.build();
    }

    private static void sesiones(SessionManagementConfigurer<HttpSecurity> sm) {
        sm.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED);
    }

    private static void denegado(HttpServletRequest req, HttpServletResponse res,
                                 org.springframework.security.access.AccessDeniedException ex) throws IOException {
        res.setStatus(HttpStatus.FORBIDDEN.value());
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.getWriter().write(ErrorJson.json("No tiene permiso para realizar esta accion.", req));
    }

    /** Cuerpo de error JSON en es-CO (RNF-03), igual a {@code ErrorRespuesta}. */
    public static final class ErrorJson {

        private ErrorJson() {
        }

        static String json(String mensaje, HttpServletRequest req) {
            return "{\"timestamp\":\"" + Instant.now() + "\",\"mensaje\":\"" + mensaje + "\",\"ruta\":\""
                    + req.getRequestURI() + "\"}";
        }

    }

}
