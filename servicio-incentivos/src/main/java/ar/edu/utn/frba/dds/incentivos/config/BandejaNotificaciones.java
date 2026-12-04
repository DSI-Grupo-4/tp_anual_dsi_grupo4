package ar.edu.utn.frba.dds.incentivos.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import ar.edu.utn.frba.dds.incentivos.observabilidad.ContextoTraza;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Bandeja durable local: confirma recepción y enrutamiento antes de borrar cada solicitud. */
@Component
public class BandejaNotificaciones {
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final Path directorio;
    private final ContextoTraza contexto;
    /** Sin trazas: lo usan los tests y las ejecuciones con TRACING_HABILITADO=false. */
    public BandejaNotificaciones(RabbitTemplate rabbit, ObjectMapper mapper, String directorio) {
        this(rabbit, mapper, directorio, ContextoTraza.NINGUNO);
    }
    @Autowired
    public BandejaNotificaciones(RabbitTemplate rabbit, ObjectMapper mapper,
            @Value("${notificaciones.pendientes-dir:.datos/incentivos/notificaciones-pendientes}") String directorio,
            ContextoTraza contexto) {
        this.rabbit = rabbit; this.mapper = mapper; this.directorio = Path.of(directorio); this.contexto = contexto;
    }
    public synchronized void guardar(Object solicitud) {
        Map<String,Object> datos = mapper.convertValue(solicitud, new TypeReference<Map<String,Object>>() {});
        String id = UUID.nameUUIDFromBytes(datos.get("eventoId").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        // La publicación ocurre después, en otra tarea: se guarda el contexto de la traza para no cortarla.
        String traceparent = contexto.capturar();
        if (traceparent != null) datos.put("_traceparent", traceparent);
        try {
            Files.createDirectories(directorio);
            Path destino = directorio.resolve(id + ".json");
            if (Files.exists(destino)) return;
            Path temporal = Files.createTempFile(directorio, "pendiente-", ".tmp");
            mapper.writeValue(temporal.toFile(), datos);
            Files.move(temporal, destino, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.io.IOException e) { throw new IllegalStateException("No se pudo guardar la notificación pendiente", e); }
    }
    @Scheduled(fixedDelayString = "${notificaciones.reintento-ms:5000}")
    public void publicarPendientes() {
        if (!Files.exists(directorio)) return;
        try (var archivos = Files.list(directorio)) {
            for (Path archivo : archivos.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                try {
                    Map<String,Object> solicitud = mapper.readValue(archivo.toFile(), new TypeReference<Map<String,Object>>() {});
                    // El contexto viaja en el archivo, no en el mensaje: se saca antes de publicar.
                    Object guardado = solicitud.remove("_traceparent");
                    contexto.dentroDe(guardado instanceof String s ? s : null, "reenvio-notificacion-pendiente",
                            () -> publicar(solicitud));
                    Files.delete(archivo);
                } catch (Exception e) {
                    if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                    org.slf4j.LoggerFactory.getLogger(getClass()).warn("Notificación pendiente {}: {}", archivo.getFileName(), e.getMessage());
                    break;
                }
            }
        } catch (java.io.IOException e) { throw new IllegalStateException("No se pudo leer la bandeja de notificaciones", e); }
    }
    private void publicar(Map<String,Object> solicitud) throws Exception {
        CorrelationData correlacion = new CorrelationData(UUID.randomUUID().toString());
        rabbit.convertAndSend("donatrack.notificaciones", "notificacion.solicitada", solicitud, correlacion);
        var confirmacion = correlacion.getFuture().get(5, TimeUnit.SECONDS);
        if (!confirmacion.isAck() || correlacion.getReturned() != null)
            throw new IllegalStateException("RabbitMQ no confirmó el enrutamiento");
        org.slf4j.LoggerFactory.getLogger(getClass()).info("Notificación del evento {} publicada en RabbitMQ", solicitud.get("eventoId"));
    }
}
