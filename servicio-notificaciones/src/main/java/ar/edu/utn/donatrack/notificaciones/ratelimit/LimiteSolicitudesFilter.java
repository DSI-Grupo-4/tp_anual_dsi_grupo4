package ar.edu.utn.donatrack.notificaciones.ratelimit;

import ar.edu.utn.donatrack.notificaciones.ratelimit.LimiteSolicitudesProperties.Categoria;
import ar.edu.utn.donatrack.notificaciones.ratelimit.LimiteSolicitudesProperties.Limite;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limitación de solicitudes entrantes (Entrega 7, requerimiento 3).
 *
 * Por cada solicitud: si la ruta está excluida pasa sin contar; si no, identifica al
 * solicitante, elige la categoría (lectura, escritura, graphql o servicio) y consume
 * una ficha de su balde. Sin fichas responde 429 Too Many Requests con Retry-After y
 * cuenta el rechazo en donatrack_rate_limit_rechazos_total.
 *
 * Se registra después de Spring Security (LimiteSolicitudesConfig): las solicitudes
 * sin token válido o sin permiso ya fueron rechazadas con 401/403 y no gastan cupo.
 */
public class LimiteSolicitudesFilter extends OncePerRequestFilter {

    static final String METRICA_RECHAZOS = "donatrack.rate_limit.rechazos";
    static final String HEADER_LIMITE = "X-RateLimit-Limit";
    static final String HEADER_RESTANTES = "X-RateLimit-Remaining";

    private static final Logger log = LoggerFactory.getLogger(LimiteSolicitudesFilter.class);
    private static final AntPathMatcher RUTAS = new AntPathMatcher();

    private final LimiteSolicitudesProperties propiedades;
    private final LimitadorSolicitudes limitador;
    private final MeterRegistry registry;

    LimiteSolicitudesFilter(LimiteSolicitudesProperties propiedades, LimitadorSolicitudes limitador,
                            MeterRegistry registry) {
        this.propiedades = propiedades;
        this.limitador = limitador;
        this.registry = registry;
        // Series en cero desde el arranque, para que increase() en Grafana tenga base.
        for (Categoria categoria : Categoria.values()) {
            for (Solicitante.Tipo tipo : Solicitante.Tipo.values()) {
                rechazos(categoria, tipo);
            }
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        return propiedades.getExcluidos().stream().anyMatch(patron -> RUTAS.match(patron, ruta));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Solicitante solicitante = Solicitante.de(request);
        Categoria categoria = categoria(request, solicitante);
        Limite limite = propiedades.de(categoria);
        BaldeDeTokens.Consumo consumo = limitador.intentar(
                categoria.etiqueta() + "|" + solicitante.clave(), limite.getCapacidad(), limite.getPeriodo());

        response.setHeader(HEADER_LIMITE, String.valueOf(consumo.limite()));
        response.setHeader(HEADER_RESTANTES, String.valueOf(consumo.restantes()));
        if (consumo.permitido()) {
            chain.doFilter(request, response);
            return;
        }
        rechazos(categoria, solicitante.tipo()).increment();
        log.debug("429 para {} en {} {} (categoría {}, reintentar en {}s)", solicitante.clave(),
                request.getMethod(), request.getRequestURI(), categoria.etiqueta(), consumo.reintentarEnSegundos());
        rechazar(response, consumo.reintentarEnSegundos());
    }

    static Categoria categoria(HttpServletRequest request, Solicitante solicitante) {
        if (solicitante.tipo() == Solicitante.Tipo.SERVICIO) {
            return Categoria.SERVICIO;
        }
        String ruta = request.getRequestURI().substring(request.getContextPath().length());
        if (ruta.equals("/graphql") || ruta.startsWith("/graphql/")) {
            return Categoria.GRAPHQL;
        }
        return switch (request.getMethod()) {
            case "GET", "HEAD", "OPTIONS" -> Categoria.LECTURA;
            default -> Categoria.ESCRITURA;
        };
    }

    /** Mismo formato de error que el resto de la API ({"error": ...}), que es el que entiende servicio-web. */
    private static void rechazar(HttpServletResponse response, long segundos) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(segundos));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"Demasiadas solicitudes. Reintentá en " + segundos
                + " segundos.\",\"reintentarEnSegundos\":" + segundos + "}");
    }

    private Counter rechazos(Categoria categoria, Solicitante.Tipo tipo) {
        return Counter.builder(METRICA_RECHAZOS)
                .description("Solicitudes rechazadas con 429 por superar el límite")
                .tags("categoria", categoria.etiqueta(), "solicitante", tipo.etiqueta())
                .register(registry);
    }
}
