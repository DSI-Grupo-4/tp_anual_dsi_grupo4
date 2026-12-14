package ar.edu.utn.frba.dds.logistica.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frba.dds.logistica.domain.rutas.Ciudad;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Direccion;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Entrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.EstadoEntrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.FotoEntrega;
import ar.edu.utn.frba.dds.logistica.dto.EntregaPublicaDTO;
import ar.edu.utn.frba.dds.logistica.repository.EntregaRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;

class ConsultaEntregasPublicasTest {

    private final EntregaRepository entregas = mock(EntregaRepository.class);
    private final ConsultaEntregasPublicas consulta = new ConsultaEntregasPublicas(entregas);

    private static Entrega entregada(int id, int donacion, int entidad, Direccion direccion, String... fotos) {
        Entrega entrega = new Entrega(id, donacion, entidad, direccion, LocalDate.of(2026, 11, 1), 1, 1, 1);
        entrega.confirmarEntregaConFotos(List.of(fotos).stream().map(url -> new FotoEntrega(url, LocalDate.of(2026, 11, 1))).toList());
        return entrega;
    }

    @Test
    void soloMuestraLasQueTienenAlMenosUnaFotoSeguraDeLaMasRecienteALaMasAntigua() throws InterruptedException {
        Entrega sinFoto = entregada(1, 10, 1, null);
        Entrega conFotoInsegura = entregada(2, 11, 1, null, "javascript:alert(1)");
        Thread.sleep(5);
        Entrega mezclada = entregada(3, 12, 1, null, "javascript:alert(1)", "https://f/mezclada.jpg");
        Thread.sleep(5);
        Entrega conFoto = entregada(4, 13, 1, null, "https://f/reciente.jpg");
        when(entregas.findByEstadoEntregaInOrderByIdEntrega(ArgumentMatchers.anyList()))
                .thenReturn(List.of(sinFoto, conFotoInsegura, mezclada, conFoto));

        List<EntregaPublicaDTO> resultado = consulta.conFoto(20);

        assertThat(resultado).extracting(EntregaPublicaDTO::idEntrega).containsExactly(4, 3);
        assertThat(resultado.get(1).fotos()).extracting(EntregaPublicaDTO.FotoVista::url).containsExactly("https://f/mezclada.jpg");
    }

    @Test
    void incluyeLasCoordenadasSoloSiLaDireccionLasTiene() {
        Direccion conCoordenadas = new Direccion("Av. San Martin", "1250", new Ciudad("Cordoba", null));
        conCoordenadas.setLatitud(-34.348);
        conCoordenadas.setLongitud(-58.795);
        Direccion sinCoordenadas = new Direccion("Otra calle", "1", null);
        when(entregas.findByEstadoEntregaInOrderByIdEntrega(ArgumentMatchers.anyList())).thenReturn(List.of(
                entregada(1, 10, 1, conCoordenadas, "https://f/a.jpg"),
                entregada(2, 11, 1, sinCoordenadas, "https://f/b.jpg")));

        List<EntregaPublicaDTO> resultado = consulta.conFoto(20);

        EntregaPublicaDTO primera = resultado.stream().filter(e -> e.idEntrega() == 1).findFirst().orElseThrow();
        EntregaPublicaDTO segunda = resultado.stream().filter(e -> e.idEntrega() == 2).findFirst().orElseThrow();
        assertThat(primera.latitud()).isEqualTo(-34.348);
        assertThat(primera.longitud()).isEqualTo(-58.795);
        assertThat(segunda.latitud()).isNull();
        assertThat(segunda.longitud()).isNull();
    }

    @Test
    void elEndpointDelMapaIncluyeMasDeCienEntregasAunqueNoTenganFoto() throws Exception {
        Direccion direccion = new Direccion("Sede", "1", null);
        direccion.setLatitud(-34.6);
        direccion.setLongitud(-58.4);
        var ubicables = java.util.stream.IntStream.rangeClosed(1, 101)
                .mapToObj(id -> entregada(id, id, 1, direccion)).toList();
        ubicables.get(0).setFotos(null); // Documentos antiguos sin lista de fotos.
        var todas = new java.util.ArrayList<>(ubicables);
        todas.add(entregada(102, 102, 1, null));
        when(entregas.findByEstadoEntregaInOrderByIdEntrega(List.of(EstadoEntrega.ENTREGADA)))
                .thenReturn(todas);
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new ar.edu.utn.frba.dds.logistica.controller.EntregasPublicasController(consulta)).build();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/publico/entregas/mapa"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(101))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].fotos").isEmpty())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[100].idEntrega").value(101));
    }

    @Test
    void rechazaUnLimiteFueraDeRango() {
        assertThatThrownBy(() -> consulta.conFoto(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> consulta.conFoto(101)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sinEstadoEntregadaNiFotosLaListaQuedaVacia() {
        when(entregas.findByEstadoEntregaInOrderByIdEntrega(List.of(EstadoEntrega.ENTREGADA))).thenReturn(List.of());

        assertThat(consulta.conFoto(20)).isEmpty();
    }
}
