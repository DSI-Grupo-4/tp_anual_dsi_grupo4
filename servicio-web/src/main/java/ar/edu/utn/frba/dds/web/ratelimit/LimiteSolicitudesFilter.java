package ar.edu.utn.frba.dds.web.ratelimit;

import ar.edu.utn.frba.dds.web.ratelimit.LimiteSolicitudesProperties.Categoria;
import ar.edu.utn.frba.dds.web.ratelimit.LimiteSolicitudesProperties.Limite;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limitación de solicitudes de los navegadores (Entrega 7, requerimiento 3).
 *
 * Igual que en los backends, pero al superar el cupo usa sendError(429): Spring Boot
 * hace el forward a /error y el navegador ve la página de error con el texto propio
 * del 429 (error.html + PaginasError). Un fetch que pide JSON recibe el JSON de error
 * estándar de Spring. En ambos casos va el header Retry-After.
 */
public class LimiteSolicitudesFilter extends OncePerRequestFilter {

    static final String METRICA_RECHAZOS = "donatrack.rate_limit.rechazos";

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
        Categoria categoria = switch (request.getMethod()) {
            case "GET", "HEAD", "OPTIONS" -> Categoria.LECTURA;
            default -> Categoria.ESCRITURA;
        };
        Limite limite = propiedades.de(categoria);
        BaldeDeTokens.Consumo consumo = limitador.intentar(
                categoria.etiqueta() + "|" + solicitante.clave(), limite.getCapacidad(), limite.getPeriodo());
        if (consumo.permitido()) {
            chain.doFilter(request, response);
            return;
        }
        rechazos(categoria, solicitante.tipo()).increment();
        log.debug("429 para {} en {} {}", solicitante.clave(), request.getMethod(), request.getRequestURI());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(consumo.reintentarEnSegundos()));
        response.sendError(HttpStatus.TOO_MANY_REQUESTS.value());
    }

    private Counter rechazos(Categoria categoria, Solicitante.Tipo tipo) {
        return Counter.builder(METRICA_RECHAZOS)
                .description("Solicitudes rechazadas con 429 por superar el límite")
                .tags("categoria", categoria.etiqueta(), "solicitante", tipo.etiqueta())
                .register(registry);
    }
}
