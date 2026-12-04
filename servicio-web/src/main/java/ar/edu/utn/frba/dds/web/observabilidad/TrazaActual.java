package ar.edu.utn.frba.dds.web.observabilidad;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Identificador de la traza de la solicitud en curso. La página de error lo muestra como
 * «código de seguimiento»: con ese código se encuentra en Grafana qué servicio falló.
 */
@Component("trazaActual")
public class TrazaActual {

    private final ObjectProvider<Tracer> tracer;

    public TrazaActual(ObjectProvider<Tracer> tracer) {
        this.tracer = tracer;
    }

    /** traceId de la solicitud actual, o null si no hay traza. */
    public String id() {
        Tracer actual = tracer.getIfAvailable();
        Span span = actual == null ? null : actual.currentSpan();
        return span == null ? null : span.context().traceId();
    }
}
