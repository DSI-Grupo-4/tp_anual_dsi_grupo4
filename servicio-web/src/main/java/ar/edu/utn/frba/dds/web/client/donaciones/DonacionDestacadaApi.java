package ar.edu.utn.frba.dds.web.client.donaciones;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Donación destacada tal como la devuelve GET /api/publico/donaciones/destacadas (DonacionDestacadaDTO). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DonacionDestacadaApi(
        String categoria,
        String subcategoria,
        BigDecimal cantidad,
        String unidadMedida,
        String entidad,
        LocalDateTime fechaEntrega) {
}
