package ar.edu.utn.frba.dds.donaciones.client;

import ar.edu.utn.frba.dds.donaciones.domain.categorias.Categoria;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.Subcategoria;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.Donacion;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EstadoTrack;
import ar.edu.utn.frba.dds.donaciones.domain.personas.Donante;
import ar.edu.utn.frba.dds.donaciones.domain.personas.EntidadBeneficiaria;
import ar.edu.utn.frba.dds.donaciones.domain.personas.MedioContacto;
import ar.edu.utn.frba.dds.donaciones.domain.personas.Persona;
import ar.edu.utn.frba.dds.donaciones.domain.personas.PersonaHumana;
import ar.edu.utn.frba.dds.donaciones.domain.personas.PersonaJuridica;
import ar.edu.utn.frba.dds.donaciones.domain.personas.TipoContacto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.util.Optional;

/** Guarda actividad de alta/entrega en disco y reintenta REST en segundo plano. */
@Component
public class IncentivosClient {

    private static final Logger logger = LoggerFactory.getLogger(IncentivosClient.class);

    private final RestClient restClient;

    public IncentivosClient(String baseUrl) {
        this(baseUrl, null);
    }

    public IncentivosClient(String baseUrl, ar.edu.utn.frba.dds.donaciones.seguridad.TokenServicio tokenServicio) {
        this(baseUrl, tokenServicio, (io.micrometer.observation.ObservationRegistry) null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public IncentivosClient(@Value("${incentivos.base-url:http://localhost:8081}") String baseUrl,
                            ar.edu.utn.frba.dds.donaciones.seguridad.TokenServicio tokenServicio,
                            org.springframework.beans.factory.ObjectProvider<io.micrometer.observation.ObservationRegistry> observaciones) {
        this(baseUrl, tokenServicio, observaciones.getIfAvailable());
    }

    /** observaciones: registro de Micrometer; con él la llamada a Incentivos lleva el traceparent. */
    public IncentivosClient(String baseUrl, ar.edu.utn.frba.dds.donaciones.seguridad.TokenServicio tokenServicio,
                            io.micrometer.observation.ObservationRegistry observaciones) {
        var transporte = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        transporte.setConnectTimeout(3000); transporte.setReadTimeout(5000);
        var builder = RestClient.builder().requestFactory(transporte).baseUrl(baseUrl);
        if (observaciones != null) builder.observationRegistry(observaciones);
        if (tokenServicio != null) builder.requestInterceptor(tokenServicio.interceptor());
        this.restClient = builder.build();
    }

    /** Sincroniza identidad y contacto sin contabilizar una donación ni completar misiones. */
    public void registrarDonante(Donante donante) {
        encolarPerfil(donante);
    }

    public void encolarPerfil(Donante donante) {
        var medio = donante.getPersona().medioPreferido();
        var perfil = new java.util.LinkedHashMap<String,String>();
        perfil.put("nombre", nombreDe(donante.getPersona()));
        perfil.put("medioContactoPreferido", medio.map(m -> mapearMedio(m.getTipo())).orElse(null));
        perfil.put("contactoPreferido", medio.map(MedioContacto::getValor).orElse(null));
        synchronized (this) {
            try {
                java.nio.file.Files.createDirectories(pendientes);
                var temporal = java.nio.file.Files.createTempFile(pendientes, "perfil-", ".tmp");
                mapper.writeValue(temporal.toFile(), contenido(donante.getId(), "perfil", perfil));
                java.nio.file.Files.move(temporal, pendientes.resolve(String.format("perfil-%020d.json", donante.getId())),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.io.IOException e) { throw new IllegalStateException("No se pudo guardar el perfil pendiente de Incentivos", e); }
        }
    }

    private void intentarPerfil(java.nio.file.Path archivo) {
        byte[] versionEnviada;
        try {
            synchronized (this) {
                if (!java.nio.file.Files.exists(archivo)) return;
                versionEnviada = java.nio.file.Files.readAllBytes(archivo);
            }

            var datos = mapper.readTree(versionEnviada);
            enLaTraza(datos, "reenvio-perfil-pendiente", () -> restClient.put().uri("/api/donantes/{id}/perfil", datos.get("donanteId").asLong())
                .body(datos.get("perfil")).retrieve().toBodilessEntity());

            synchronized (this) {
                // Si el perfil cambió mientras se esperaba la respuesta HTTP,
                // no se elimina la versión nueva: quedará para el siguiente ciclo.
                if (java.nio.file.Files.exists(archivo)
                        && java.util.Arrays.equals(versionEnviada, java.nio.file.Files.readAllBytes(archivo))) {
                    java.nio.file.Files.delete(archivo);
                }
            }
        } catch (Exception e) { logger.warn("Perfil pendiente de Incentivos {}: {}", archivo.getFileName(), e.getMessage()); }
    }

    public void registrarActividadDonacion(Donacion donacion) {
        Donante donante = donacion.getDonante();
        if (donante == null) {
            logger.warn("Donación {} sin donante asociado -- no se notifica actividad a Incentivos.",
                    donacion.getId());
            return;
        }
        ActividadDonacionRequest solicitud = construirRequest(donacion, donante);
        String nombre = String.format("%020d-%d.json", donacion.getId(), solicitud.donacionExitosa() ? 1 : 0);
        try {
            java.nio.file.Files.createDirectories(pendientes);
            java.nio.file.Path temporal = java.nio.file.Files.createTempFile(pendientes, "actividad-", ".tmp");
            mapper.writeValue(temporal.toFile(), contenido(donante.getId(), "solicitud", solicitud));
            java.nio.file.Files.move(temporal, pendientes.resolve(nombre), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) { throw new IllegalStateException("No se pudo guardar la actividad pendiente de Incentivos", e); }
    }

    @org.springframework.beans.factory.annotation.Value("${incentivos.pendientes-dir:.datos/donaciones/incentivos-pendientes}")
    private java.nio.file.Path pendientes = java.nio.file.Path.of(".datos/donaciones/incentivos-pendientes");
    @org.springframework.beans.factory.annotation.Value("${incentivos.reintento-lote:20}")
    private int maxPendientesPorEjecucion = 20;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "${incentivos.reintento-ms:5000}")
    public void enviarPendientes() {
        if (!java.nio.file.Files.exists(pendientes)) return;
        try (var archivos = java.nio.file.Files.list(pendientes)) {
            var lista = archivos.filter(p -> p.toString().endsWith(".json")).sorted().toList();
            int procesados = 0;
            for (var archivo : lista) {
                if (procesados >= maxPendientesPorEjecucion) break;
                if (archivo.getFileName().toString().startsWith("perfil-")) {
                    intentarPerfil(archivo);
                    procesados++;
                }
            }
            for (var archivo : lista) {
                if (procesados >= maxPendientesPorEjecucion) break;
                if (archivo.getFileName().toString().startsWith("perfil-")) continue;
                try {
                    var datos = mapper.readTree(archivo.toFile());
                    enLaTraza(datos, "reenvio-actividad-pendiente", () -> restClient.post().uri("/api/donantes/{id}/actividad-donacion", datos.get("donanteId").asLong())
                        .body(datos.get("solicitud")).retrieve().toBodilessEntity());
                    java.nio.file.Files.delete(archivo);
                } catch (Exception e) { logger.warn("Actividad pendiente de Incentivos {}: {}", archivo.getFileName(), e.getMessage()); break; }
                procesados++;
            }
        } catch (java.io.IOException e) { throw new IllegalStateException("No se pudo leer la bandeja de Incentivos", e); }
    }

    /**
     * Contexto de la traza guardado junto al pendiente: el reintento sale desde una tarea programada,
     * sin la solicitud original, y así la llamada a Incentivos queda dentro de la traza que la originó.
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ar.edu.utn.frba.dds.donaciones.observabilidad.ContextoTraza contexto =
            ar.edu.utn.frba.dds.donaciones.observabilidad.ContextoTraza.NINGUNO;

    private java.util.Map<String, Object> contenido(Long donanteId, String clave, Object valor) {
        var contenido = new java.util.LinkedHashMap<String, Object>();
        contenido.put("donanteId", donanteId);
        contenido.put(clave, valor);
        String traceparent = contexto.capturar();
        if (traceparent != null) contenido.put("traceparent", traceparent);
        return contenido;
    }

    private void enLaTraza(com.fasterxml.jackson.databind.JsonNode datos, String nombre,
                           ar.edu.utn.frba.dds.donaciones.observabilidad.ContextoTraza.Tarea tarea) throws Exception {
        var guardado = datos.get("traceparent");
        contexto.dentroDe(guardado == null || guardado.isNull() ? null : guardado.asText(), nombre, tarea);
    }

    private ActividadDonacionRequest construirRequest(Donacion donacion, Donante donante) {
        Persona persona = donante.getPersona();
        Optional<MedioContacto> medio = persona != null ? persona.medioPreferido() : Optional.empty();
        EntidadBeneficiaria entidad = donacion.getEntidadBeneficiaria();

        return new ActividadDonacionRequest(
                donacion.getId(),
                donacion.getSolicitudOrigen() != null ? donacion.getSolicitudOrigen().getFechaRegistro().toLocalDate() : LocalDate.now(),
                categoriaBienDe(donacion),
                donacion.getCantidadAsignada(),
                donacion.getEstadoActual() == EstadoTrack.ENTREGADA,
                entidad != null ? entidad.getId() : null,
                entidad != null ? entidad.getEntidad().getRazonSocial() : null,
                nombreDe(persona),
                medio.map(m -> mapearMedio(m.getTipo())).orElse(null),
                medio.map(MedioContacto::getValor).orElse(null));
    }

    private String categoriaBienDe(Donacion donacion) {
        return donacion.getCategoria().name();
    }

    private String nombreDe(Persona persona) {
        if (persona instanceof PersonaHumana humana) {
            return humana.nombreCompleto();
        }
        if (persona instanceof PersonaJuridica juridica) {
            return juridica.getRazonSocial();
        }
        return null;
    }

    private String mapearMedio(TipoContacto tipo) {
        return switch (tipo) {
            case EMAIL -> "EMAIL";
            case TELEFONO -> "SMS";
            case WHATSAPP -> "WHATSAPP";
        };
    }

    private record ActividadDonacionRequest(
            Long donacionId,
            LocalDate fecha,
            String categoriaNombre,
            java.math.BigDecimal cantidadBienes,
            boolean donacionExitosa,
            Long beneficiarioId,
            String beneficiarioNombre,
            String donanteNombre,
            String donanteMedioContacto,
            String donanteContacto) {
    }
}
