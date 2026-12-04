package ar.edu.utn.donatrack.notificaciones.observabilidad;

import io.micrometer.observation.ObservationPredicate;
import io.micrometer.tracing.exporter.FinishedSpan;
import io.micrometer.tracing.exporter.SpanExportingPredicate;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;

/**
 * Qué se traza y qué no (Entrega 7, persona 2). Spring ya traza las solicitudes entrantes, los
 * clientes HTTP construidos con el builder de Spring y RabbitMQ; acá se descarta el ruido:
 * la salud y las métricas que Prometheus consulta cada pocos segundos, y las tareas de sondeo.
 * Las rutas y tareas se configuran en application.properties (donatrack.trazas.*).
 */
@Configuration
public class TrazasConfig {

    /** No exporta a Tempo los spans de las rutas omitidas. El span sigue existiendo: solo no se guarda. */
    @Bean
    SpanExportingPredicate omitirRutasSinValor(
            @Value("${donatrack.trazas.omitir-rutas:/actuator}") List<String> rutas) {
        return span -> !esDeRutaOmitida(span, rutas);
    }

    /** Las tareas de sondeo (cada pocos segundos) no se observan: llenarían Tempo de trazas vacías. */
    @Bean
    ObservationPredicate omitirTareasDeSondeo(
            @Value("${donatrack.trazas.tareas-silenciadas:}") List<String> tareas) {
        return (nombre, contexto) -> !(contexto instanceof ScheduledTaskObservationContext tarea
                && tareas.contains(tarea.getTargetMethod().getName()));
    }

    static boolean esDeRutaOmitida(FinishedSpan span, List<String> rutas) {
        StringBuilder texto = new StringBuilder();
        if (span.getName() != null) {
            texto.append(span.getName());
        }
        Map<String, String> tags = span.getTags();
        if (tags != null) {
            texto.append(' ').append(tags.getOrDefault("http.url", ""));
            texto.append(' ').append(tags.getOrDefault("uri", ""));
        }
        String buscado = texto.toString();
        for (String ruta : rutas) {
            if (!ruta.isBlank() && buscado.contains(ruta.trim())) {
                return true;
            }
        }
        return false;
    }
}
