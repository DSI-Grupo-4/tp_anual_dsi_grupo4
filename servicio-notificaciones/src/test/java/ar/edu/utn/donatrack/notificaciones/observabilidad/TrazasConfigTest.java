package ar.edu.utn.donatrack.notificaciones.observabilidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.exporter.FinishedSpan;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TrazasConfigTest {

    private static FinishedSpan span(String nombre, Map<String, String> tags) {
        FinishedSpan span = mock(FinishedSpan.class);
        when(span.getName()).thenReturn(nombre);
        when(span.getTags()).thenReturn(tags);
        return span;
    }

    @Test
    void omiteSaludYMetricasPeroNoLasOperacionesDeNegocio() {
        List<String> rutas = List.of("/actuator", "/css/");
        assertThat(TrazasConfig.esDeRutaOmitida(span("http get /actuator/prometheus", Map.of()), rutas)).isTrue();
        assertThat(TrazasConfig.esDeRutaOmitida(span("http get /**", Map.of("http.url", "/css/sitio.css")), rutas)).isTrue();
        assertThat(TrazasConfig.esDeRutaOmitida(span("http post /api/donaciones", Map.of("uri", "/api/donaciones")), rutas)).isFalse();
    }

    @Test
    void sinRutasConfiguradasNoOmiteNada() {
        assertThat(TrazasConfig.esDeRutaOmitida(span("http get /actuator/health", Map.of()), List.of(""))).isFalse();
        assertThat(TrazasConfig.esDeRutaOmitida(span(null, null), List.of("/actuator"))).isFalse();
    }
}
