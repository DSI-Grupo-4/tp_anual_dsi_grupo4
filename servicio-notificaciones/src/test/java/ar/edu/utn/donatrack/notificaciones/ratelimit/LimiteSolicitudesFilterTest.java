package ar.edu.utn.donatrack.notificaciones.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Prueba de aceptación de la Persona 4 sin levantar Spring: el reloj es falso para
 * poder "esperar" sin dormir el test.
 */
class LimiteSolicitudesFilterTest {

    private final AtomicLong reloj = new AtomicLong(0);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private LimiteSolicitudesFilter filtro;

    @BeforeEach
    void configurar() {
        var propiedades = new LimiteSolicitudesProperties();
        propiedades.setLectura(new LimiteSolicitudesProperties.Limite(3, Duration.ofMinutes(1)));
        propiedades.setEscritura(new LimiteSolicitudesProperties.Limite(2, Duration.ofMinutes(1)));
        propiedades.setGraphql(new LimiteSolicitudesProperties.Limite(1, Duration.ofMinutes(1)));
        propiedades.setServicio(new LimiteSolicitudesProperties.Limite(10, Duration.ofMinutes(1)));
        filtro = new LimiteSolicitudesFilter(propiedades, new LimitadorSolicitudes(reloj::get), registry);
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void superarElLimiteDevuelve429ConRetryAfterYCuentaElRechazo() throws Exception {
        comoUsuario("usuario-a");
        for (int i = 0; i < 3; i++) {
            assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse rechazada = get("/api/donaciones/1");

        assertThat(rechazada.getStatus()).isEqualTo(429);
        assertThat(rechazada.getHeader("Retry-After")).isEqualTo("20"); // 3 por minuto → una ficha cada 20 s
        assertThat(rechazada.getHeader("X-RateLimit-Limit")).isEqualTo("3");
        assertThat(rechazada.getHeader("X-RateLimit-Remaining")).isEqualTo("0");
        assertThat(rechazada.getContentAsString()).contains("\"error\"").contains("20 segundos");
        assertThat(rechazos("lectura", "usuario")).isEqualTo(1.0);
    }

    @Test
    void otroUsuarioConservaSuCupo() throws Exception {
        comoUsuario("usuario-a");
        for (int i = 0; i < 4; i++) {
            get("/api/donaciones/1");
        }
        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(429);

        comoUsuario("usuario-b");
        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(200);
    }

    @Test
    void alRecuperarCupoVuelveAAceptar() throws Exception {
        comoUsuario("usuario-a");
        for (int i = 0; i < 3; i++) {
            get("/api/donaciones/1");
        }
        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(429);

        reloj.addAndGet(Duration.ofSeconds(19).toNanos());
        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(429);
        reloj.addAndGet(Duration.ofSeconds(1).toNanos());
        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(200);
    }

    @Test
    void lecturaYEscrituraTienenCuposSeparados() throws Exception {
        comoUsuario("usuario-a");
        assertThat(pedido("POST", "/api/donaciones").getStatus()).isEqualTo(200);
        assertThat(pedido("PUT", "/api/donaciones/1").getStatus()).isEqualTo(200);
        assertThat(pedido("DELETE", "/api/donaciones/1").getStatus()).isEqualTo(429);

        assertThat(get("/api/donaciones/1").getStatus()).isEqualTo(200);
        assertThat(rechazos("escritura", "usuario")).isEqualTo(1.0);
    }

    @Test
    void graphqlTieneCupoPropio() throws Exception {
        comoUsuario("usuario-a");
        assertThat(pedido("POST", "/graphql").getStatus()).isEqualTo(200);
        assertThat(pedido("POST", "/graphql").getStatus()).isEqualTo(429);
        assertThat(pedido("POST", "/api/donaciones").getStatus()).isEqualTo(200);
    }

    @Test
    void anonimosSeIdentificanPorIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            get("/api/publico/donaciones/destacadas", "10.0.0.1");
        }
        assertThat(get("/api/publico/donaciones/destacadas", "10.0.0.1").getStatus()).isEqualTo(429);
        assertThat(get("/api/publico/donaciones/destacadas", "10.0.0.2").getStatus()).isEqualTo(200);
        assertThat(rechazos("lectura", "anonimo")).isEqualTo(1.0);
    }

    @Test
    void lasCuentasDeServicioUsanElCupoDeServicio() throws Exception {
        comoServicio("servicio-web");
        for (int i = 0; i < 10; i++) {
            assertThat(get("/api/donaciones/pendientes").getStatus()).isEqualTo(200);
        }
        assertThat(get("/api/donaciones/pendientes").getStatus()).isEqualTo(429);
        assertThat(rechazos("servicio", "servicio")).isEqualTo(1.0);
    }

    @Test
    void saludYMetricasNoSeLimitan() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertThat(get("/actuator/prometheus").getStatus()).isEqualTo(200);
            assertThat(get("/actuator/health").getStatus()).isEqualTo(200);
        }
        assertThat(get("/actuator/prometheus").getHeader("X-RateLimit-Limit")).isNull();
    }

    @Test
    void lasSeriesDeRechazosExistenDesdeElArranque() {
        assertThat(registry.find(LimiteSolicitudesFilter.METRICA_RECHAZOS).counters()).hasSize(12);
    }

    private MockHttpServletResponse get(String ruta) throws Exception {
        return pedido("GET", ruta);
    }

    private MockHttpServletResponse get(String ruta, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", ruta);
        request.setRemoteAddr(ip);
        return ejecutar(request);
    }

    private MockHttpServletResponse pedido(String metodo, String ruta) throws Exception {
        return ejecutar(new MockHttpServletRequest(metodo, ruta));
    }

    private MockHttpServletResponse ejecutar(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filtro.doFilter(request, response, new MockFilterChain());
        return response;
    }

    private double rechazos(String categoria, String solicitante) {
        return registry.get(LimiteSolicitudesFilter.METRICA_RECHAZOS)
                .tags("categoria", categoria, "solicitante", solicitante).counter().count();
    }

    private static void comoUsuario(String sub) {
        autenticar(Map.of("sub", sub, "preferred_username", sub, "azp", "servicio-web"));
    }

    private static void comoServicio(String cliente) {
        autenticar(Map.of("sub", "id-" + cliente, "preferred_username", "service-account-" + cliente, "azp", cliente));
    }

    private static void autenticar(Map<String, Object> claims) {
        Jwt jwt = new Jwt("token", Instant.now(), Instant.now().plusSeconds(300), Map.of("alg", "none"), claims);
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }
}
