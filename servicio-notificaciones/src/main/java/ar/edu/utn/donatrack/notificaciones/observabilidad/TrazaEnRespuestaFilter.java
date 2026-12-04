package ar.edu.utn.donatrack.notificaciones.observabilidad;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Devuelve el identificador de la traza en el encabezado X-Trace-Id de cada respuesta.
 * Con ese valor se busca toda la operación en Grafana (variable traceId del dashboard
 * «Logs y trazas») sin tener que adivinarla por la hora. Corre después del filtro de
 * observación de Spring, que es quien abre la traza de la solicitud.
 */
@Component
public class TrazaEnRespuestaFilter extends OncePerRequestFilter implements Ordered {

    public static final String ENCABEZADO = "X-Trace-Id";

    private final ObjectProvider<Tracer> tracer;

    public TrazaEnRespuestaFilter(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Tracer actual = tracer.getIfAvailable();
        Span span = actual == null ? null : actual.currentSpan();
        if (span != null) {
            response.setHeader(ENCABEZADO, span.context().traceId());
        }
        chain.doFilter(request, response);
    }
}
