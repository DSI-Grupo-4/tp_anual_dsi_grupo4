package ar.edu.utn.frba.dds.web.client.logistica;

import ar.edu.utn.frba.dds.web.error.RecursoNoEncontradoException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Cliente del servicio de Logística. Cada persona agrega los métodos que necesitan sus pantallas. */
@Component
public class LogisticaClient {

    private final RestClient http;

    public LogisticaClient(@Qualifier("logistica") RestClient http) {
        this.http = http;
    }

    /** GET /api/entregas */
    public List<EntregaApi> entregas() {
        return http.get().uri("/api/entregas").retrieve().body(new ParameterizedTypeReference<>() { });
    }

    /** Entregas ubicables para el mapa, sin el filtro de fotos de la galería. */
    public List<EntregaPublicaApi> entregasParaMapa() {
        try {
            return http.get().uri("/api/publico/entregas/mapa")
                    .retrieve().body(new ParameterizedTypeReference<>() { });
        } catch (RecursoNoEncontradoException anterior) {
            return entregasCompatibles().stream().filter(EntregaPublicaApi::tieneCoordenadas).toList();
        }
    }

    public List<EntregaPublicaApi> entregasPublicas(int limite) {
        try {
            return http.get().uri("/api/publico/entregas?limite={limite}", limite)
                    .retrieve().body(new ParameterizedTypeReference<>() { });
        } catch (RecursoNoEncontradoException anterior) {
            return entregasCompatibles().stream()
                    .filter(e -> !e.fotos().isEmpty())
                    .sorted(Comparator.comparing(EntregaPublicaApi::fechaHoraEntrega,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(limite).toList();
        }
    }

    // El despliegue anterior de Render carece de las dos rutas públicas.
    // Ante un 404 se proyectan solo los campos que expone EntregaPublicaDTO.
    private List<EntregaPublicaApi> entregasCompatibles() {
        List<EntregaAnterior> lista = http.get().uri("/api/entregas")
                .retrieve().body(new ParameterizedTypeReference<>() { });
        return lista.stream().filter(e -> "ENTREGADA".equals(e.estadoEntrega()))
                .map(EntregaAnterior::publica).toList();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Coordenadas(Double latitud, Double longitud) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record EntregaAnterior(Integer idEntrega, Integer idDonacionAsociada,
            Integer idEntidadBeneficiariaAsociada, String estadoEntrega, LocalDateTime fechaHoraEntrega,
            Coordenadas direccionDestino, List<EntregaPublicaApi.FotoApi> fotos) {

        EntregaPublicaApi publica() {
            List<EntregaPublicaApi.FotoApi> seguras = fotos == null ? List.of() : fotos.stream()
                    .filter(f -> f != null && f.url() != null && f.url().matches("(?i)https?://.+"))
                    .toList();
            return new EntregaPublicaApi(idEntrega, idDonacionAsociada, idEntidadBeneficiariaAsociada,
                    fechaHoraEntrega, direccionDestino == null ? null : direccionDestino.latitud(),
                    direccionDestino == null ? null : direccionDestino.longitud(), seguras);
        }
    }
}
