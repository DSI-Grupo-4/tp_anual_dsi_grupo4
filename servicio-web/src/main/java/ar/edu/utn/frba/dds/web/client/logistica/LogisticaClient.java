package ar.edu.utn.frba.dds.web.client.logistica;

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
        return http.get().uri("/api/publico/entregas/mapa")
                .retrieve().body(new ParameterizedTypeReference<>() { });
    }

    /** GET /api/publico/entregas: para la galería de la landing. Es pública, no exige ningún token. */
    public List<EntregaPublicaApi> entregasPublicas(int limite) {
        return http.get().uri("/api/publico/entregas?limite={limite}", limite)
                .retrieve().body(new ParameterizedTypeReference<>() { });
    }
}
