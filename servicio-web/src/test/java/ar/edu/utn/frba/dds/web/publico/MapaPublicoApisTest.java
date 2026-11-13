package ar.edu.utn.frba.dds.web.publico;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frba.dds.web.client.donaciones.DonacionApi;
import ar.edu.utn.frba.dds.web.client.donaciones.DonacionesClient;
import ar.edu.utn.frba.dds.web.client.donaciones.EntidadApi;
import ar.edu.utn.frba.dds.web.client.logistica.EntregaPublicaApi;
import ar.edu.utn.frba.dds.web.client.logistica.LogisticaClient;
import ar.edu.utn.frba.dds.web.error.BackendNoDisponibleException;
import ar.edu.utn.frba.dds.web.error.ServicioBackend;
import ar.edu.utn.frba.dds.web.mapa.Marcador;
import ar.edu.utn.frba.dds.web.mapa.MarcadoresMapa;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class MapaPublicoApisTest {

    private final LogisticaClient logistica = mock(LogisticaClient.class);
    private final DonacionesClient donaciones = mock(DonacionesClient.class);
    private final MapaPublicoApis mapa = new MapaPublicoApis(logistica, donaciones);

    @Test
    void muestraUnMarcadorPorEntregaConCoordenadasConElNombreDeLaEntidad() {
        when(logistica.entregasPublicas(100)).thenReturn(List.of(
                new EntregaPublicaApi(1, 15, 3, LocalDateTime.of(2026, 11, 3, 17, 30), -34.348, -58.795, List.of()),
                new EntregaPublicaApi(2, 16, 4, LocalDateTime.of(2026, 11, 1, 10, 0), null, null, List.of())));
        when(donaciones.entidades()).thenReturn(List.of(
                new EntidadApi(3L, true, null, new EntidadApi.PersonaJuridica("Comedor Escobar Sonrisas"))));
        when(donaciones.donaciones()).thenReturn(List.of(
                new DonacionApi(15L, "Arroz 1 kg", new BigDecimal("20"), "KILOGRAMO", "ALIMENTOS", "ARROZ", "ENTREGADA", 3L)));

        MarcadoresMapa resultado = mapa.entregasRealizadas();

        assertThat(resultado.origen()).isEqualTo(MarcadoresMapa.Origen.REAL);
        assertThat(resultado.marcadores()).hasSize(1);
        Marcador marcador = resultado.marcadores().get(0);
        assertThat(marcador.lat()).isEqualTo(-34.348);
        assertThat(marcador.lng()).isEqualTo(-58.795);
        assertThat(marcador.titulo()).isEqualTo("Comedor Escobar Sonrisas");
        assertThat(marcador.detalle()).isEqualTo("Arroz 1 kg");
        assertThat(marcador.tipo()).isEqualTo(Marcador.ENTREGA);
    }

    @Test
    void sinNingunaEntregaConCoordenadasElOrigenEsSinCoordenadas() {
        when(logistica.entregasPublicas(100)).thenReturn(List.of(
                new EntregaPublicaApi(1, 15, 3, LocalDateTime.now(), null, null, List.of())));

        MarcadoresMapa resultado = mapa.entregasRealizadas();

        assertThat(resultado.origen()).isEqualTo(MarcadoresMapa.Origen.SIN_COORDENADAS);
        assertThat(resultado.marcadores()).isEmpty();
    }

    @Test
    void siLogisticaNoRespondeElMapaQuedaVacioSinCoordenadas() {
        when(logistica.entregasPublicas(100)).thenThrow(new BackendNoDisponibleException(ServicioBackend.LOGISTICA, 0, null));

        MarcadoresMapa resultado = mapa.entregasRealizadas();

        assertThat(resultado.origen()).isEqualTo(MarcadoresMapa.Origen.SIN_COORDENADAS);
        assertThat(resultado.marcadores()).isEmpty();
    }

    @Test
    void siDonacionesNoRespondeElMarcadorQuedaConTituloYDetalleGenerico() {
        when(logistica.entregasPublicas(100)).thenReturn(List.of(
                new EntregaPublicaApi(1, 15, 3, LocalDateTime.now(), -34.348, -58.795, List.of())));
        when(donaciones.entidades()).thenThrow(new BackendNoDisponibleException(ServicioBackend.DONACIONES, 0, null));
        when(donaciones.donaciones()).thenThrow(new BackendNoDisponibleException(ServicioBackend.DONACIONES, 0, null));

        MarcadoresMapa resultado = mapa.entregasRealizadas();

        assertThat(resultado.origen()).isEqualTo(MarcadoresMapa.Origen.REAL);
        assertThat(resultado.marcadores()).singleElement().satisfies(m -> {
            assertThat(m.titulo()).isEqualTo("Entrega realizada");
            assertThat(m.detalle()).isEqualTo("Donación entregada");
        });
    }
}
