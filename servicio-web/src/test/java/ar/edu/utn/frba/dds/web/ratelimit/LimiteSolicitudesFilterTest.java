package ar.edu.utn.frba.dds.web.ratelimit;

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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

class LimiteSolicitudesFilterTest {

    private final AtomicLong reloj = new AtomicLong(0);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private LimiteSolicitudesFilter filtro;

    @BeforeEach
    void configurar() {
        var propiedades = new LimiteSolicitudesProperties();
        propiedades.setLectura(new LimiteSolicitudesProperties.Limite(3, Duration.ofMinutes(1)));
        propiedades.setEscritura(new LimiteSolicitudesProperties.Limite(1, Duration.ofMinutes(1)));
        filtro = new LimiteSolicitudesFilter(propiedades, new LimitadorSolicitudes(reloj::get), registry);
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void superarElLimiteDevuelve429ConRetryAfter() throws Exception {
        conSesion("sub-a");
        for (int i = 0; i < 3; i++) {
            assertThat(pedido("GET", "/donante").getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse rechazada = pedido("GET", "/donante");

        assertThat(rechazada.getStatus()).isEqualTo(429);
        assertThat(rechazada.getHeader("Retry-After")).isEqualTo("20");
        assertThat(registry.get(LimiteSolicitudesFilter.METRICA_RECHAZOS)
                .tags("categoria", "lectura", "solicitante", "usuario").counter().count()).isEqualTo(1.0);
    }

    @Test
    void otroUsuarioConservaSuCupoYSeRecuperaConElTiempo() throws Exception {
        conSesion("sub-a");
        assertThat(pedido("POST", "/donante/donaciones").getStatus()).isEqualTo(200);
        assertThat(pedido("POST", "/donante/donaciones").getStatus()).isEqualTo(429);

        conSesion("sub-b");
        assertThat(pedido("POST", "/donante/donaciones").getStatus()).isEqualTo(200);

        conSesion("sub-a");
        reloj.addAndGet(Duration.ofMinutes(1).toNanos());
        assertThat(pedido("POST", "/donante/donaciones").getStatus()).isEqualTo(200);
    }

    @Test
    void sinSesionSeLimitaPorIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            pedido("GET", "/", "10.0.0.1");
        }
        assertThat(pedido("GET", "/", "10.0.0.1").getStatus()).isEqualTo(429);
        assertThat(pedido("GET", "/", "10.0.0.2").getStatus()).isEqualTo(200);
    }

    @Test
    void recursosEstaticosSaludYPaginaDeErrorNoSeLimitan() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertThat(pedido("GET", "/css/estilos.css").getStatus()).isEqualTo(200);
            assertThat(pedido("GET", "/actuator/prometheus").getStatus()).isEqualTo(200);
            assertThat(pedido("GET", "/error").getStatus()).isEqualTo(200);
        }
    }

    private MockHttpServletResponse pedido(String metodo, String ruta) throws Exception {
        return pedido(metodo, ruta, "127.0.0.1");
    }

    private MockHttpServletResponse pedido(String metodo, String ruta, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(metodo, ruta);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filtro.doFilter(request, response, new MockFilterChain());
        return response;
    }

    private static void conSesion(String sub) {
        OidcIdToken idToken = new OidcIdToken("id-token", Instant.now(), Instant.now().plusSeconds(300),
                Map.of("sub", sub, "preferred_username", "usuario-" + sub));
        var roles = List.of(new SimpleGrantedAuthority("ROLE_DONANTE"));
        var usuario = new DefaultOidcUser(roles, idToken, "preferred_username");
        SecurityContextHolder.getContext().setAuthentication(
                new OAuth2AuthenticationToken(usuario, roles, "keycloak"));
    }
}
