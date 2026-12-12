package ar.edu.utn.frba.dds.web.client.logistica;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Entrega entregada y con foto tal como la devuelve GET /api/publico/entregas (EntregaPublicaDTO).
 * Para la galería y el mapa públicos: sin dirección de texto ni camión.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EntregaPublicaApi(
        Integer idEntrega,
        Integer idDonacionAsociada,
        Integer idEntidadBeneficiariaAsociada,
        LocalDateTime fechaHoraEntrega,
        Double latitud,
        Double longitud,
        List<FotoApi> fotos) {

    public List<FotoApi> fotos() {
        return fotos == null ? List.of() : fotos;
    }

    public boolean tieneCoordenadas() {
        return latitud != null && longitud != null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FotoApi(String url, LocalDate fecha) {
    }
}
