package ar.edu.utn.frba.dds.donaciones.observabilidad;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Guarda y retoma el contexto de la traza entre un pedido y un envío diferido.
 * Las notificaciones pasan por una bandeja de archivos y se publican en RabbitMQ desde una tarea
 * programada, es decir, fuera de la solicitud que las originó: sin esto, la traza se cortaría ahí.
 * Al guardar se captura el encabezado W3C traceparent y al publicar se abre un span hijo de esa traza.
 */
@Component
public class ContextoTraza {

    public static final String ENCABEZADO = "traceparent";
    /** Sin trazas (tests o TRACING_HABILITADO=false): no captura nada y ejecuta las tareas directamente. */
    public static final ContextoTraza NINGUNO = new ContextoTraza((Tracer) null, (Propagator) null);

    @FunctionalInterface
    public interface Tarea {
        void ejecutar() throws Exception;
    }

    private final Tracer tracer;
    private final Propagator propagator;

    @Autowired
    public ContextoTraza(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(tracer.getIfAvailable(), propagator.getIfAvailable());
    }

    public ContextoTraza(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** traceparent de la traza en curso, o null si no hay traza. */
    public String capturar() {
        if (tracer == null || propagator == null) {
            return null;
        }
        Span actual = tracer.currentSpan();
        if (actual == null) {
            return null;
        }
        Map<String, String> portador = new HashMap<>();
        propagator.inject(actual.context(), portador, Map::put);
        return portador.get(ENCABEZADO);
    }

    /** Ejecuta la tarea dentro de un span hijo de la traza guardada (o sin padre si no hay traceparent). */
    public void dentroDe(String traceparent, String nombre, Tarea tarea) throws Exception {
        if (tracer == null || propagator == null || traceparent == null || traceparent.isBlank()) {
            tarea.ejecutar();
            return;
        }
        Map<String, String> portador = new HashMap<>();
        portador.put(ENCABEZADO, traceparent);
        Span span = propagator.extract(portador, Map::get).name(nombre).start();
        try (Tracer.SpanInScope ignorado = tracer.withSpan(span)) {
            tarea.ejecutar();
        } catch (Exception | Error e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
