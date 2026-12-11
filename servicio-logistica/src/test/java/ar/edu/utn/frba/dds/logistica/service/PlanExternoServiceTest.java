package ar.edu.utn.frba.dds.logistica.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frba.dds.logistica.domain.eventos.GestorEventos;
import ar.edu.utn.frba.dds.logistica.domain.eventos.TipoEvento;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Camion;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Chofer;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Ciudad;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Direccion;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Entrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.EstadoCamion;
import ar.edu.utn.frba.dds.logistica.domain.rutas.EstadoEntrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.GestorRutas;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Parada;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Provincia;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Ruta;
import ar.edu.utn.frba.dds.logistica.dto.ParadaPlanificadaDTO;
import ar.edu.utn.frba.dds.logistica.dto.PlanExternoDTO;
import ar.edu.utn.frba.dds.logistica.dto.RutaPlanificadaDTO;
import ar.edu.utn.frba.dds.logistica.repository.EntregaRepository;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// Resultado que un planificador externo informa por la URL de callback
// (POST /api/planificador/callback): a qué camión le tocan qué entregas, agrupadas en paradas.
class PlanExternoServiceTest {

    private EntregaRepository entregaRepository;
    private CamionService camionService;
    private ChoferService choferService;
    private GestorRutas gestorRutas;
    private GestorEventos gestorEventos;
    private PlanificadorService planificador;

    @BeforeEach
    void preparar() {
        entregaRepository = mock(EntregaRepository.class);
        camionService = mock(CamionService.class);
        choferService = mock(ChoferService.class);
        gestorRutas = mock(GestorRutas.class);
        gestorEventos = mock(GestorEventos.class);
        planificador = new PlanificadorService(entregaRepository, camionService, choferService, gestorRutas, gestorEventos);
        when(gestorRutas.registrarRutaExterna(any(), any(), any())).thenAnswer(invocacion -> new Ruta(
                null, invocacion.getArgument(0), invocacion.getArgument(1),
                LocalDate.now().plusDays(1), invocacion.getArgument(2)));
    }

    private static Direccion direccion() {
        return new Direccion("Falsa", "123", new Ciudad("CABA", new Provincia("Buenos Aires")));
    }

    private Camion camion(int id) {
        Camion camion = new Camion(id, "AA" + id + "00BB", 500, 3, 1000, EstadoCamion.DISPONIBLE);
        when(camionService.buscar(id)).thenReturn(camion);
        return camion;
    }

    private Entrega entrega(int id, int idEntidad) {
        Entrega entrega = new Entrega(id, 100 + id, idEntidad, direccion(), LocalDate.now(), 10, 1, 1);
        when(entregaRepository.buscarPorId(id)).thenReturn(entrega);
        return entrega;
    }

    private static RutaPlanificadaDTO ruta(int idCamion, Integer idChofer, List<Integer>... paradas) {
        RutaPlanificadaDTO ruta = new RutaPlanificadaDTO();
        ruta.setIdCamion(idCamion);
        ruta.setIdChofer(idChofer);
        ruta.setParadas(Arrays.stream(paradas).map(ids -> {
            ParadaPlanificadaDTO parada = new ParadaPlanificadaDTO();
            parada.setEntregasIds(ids);
            return parada;
        }).toList());
        return ruta;
    }

    private static PlanExternoDTO plan(RutaPlanificadaDTO... rutas) {
        PlanExternoDTO plan = new PlanExternoDTO();
        plan.setRutas(List.of(rutas));
        return plan;
    }

    @Test
    void registraLaRutaConSusParadasYEmiteUnEventoPorEntrega() {
        Camion camion = camion(1);
        Chofer chofer = mock(Chofer.class);
        when(choferService.buscar(7)).thenReturn(chofer);
        Entrega primera = entrega(1, 10);
        Entrega segunda = entrega(2, 10);
        Entrega tercera = entrega(3, 20);

        List<Ruta> rutas = planificador.registrarPlanExterno(plan(ruta(1, 7, List.of(1, 2), List.of(3))));

        assertThat(rutas).hasSize(1);
        Ruta ruta = rutas.get(0);
        assertThat(ruta.getCamionAsociado()).isSameAs(camion);
        assertThat(ruta.getChofer()).isSameAs(chofer);
        List<Parada> paradas = ruta.getParadas();
        assertThat(paradas).hasSize(2);
        assertThat(paradas.get(0).getIdEntidadBeneficiariaAsociada()).isEqualTo(10);
        assertThat(paradas.get(0).getEntregas()).containsExactly(primera, segunda);
        assertThat(paradas.get(1).getIdEntidadBeneficiariaAsociada()).isEqualTo(20);
        assertThat(paradas.get(1).getEntregas()).containsExactly(tercera);
        verify(gestorEventos).crearEvento(TipoEvento.RUTA_PLANIFICADA, primera);
        verify(gestorEventos).crearEvento(TipoEvento.RUTA_PLANIFICADA, segunda);
        verify(gestorEventos).crearEvento(TipoEvento.RUTA_PLANIFICADA, tercera);
        verify(gestorEventos, times(3)).crearEvento(any(), any());
    }

    @Test
    void lasEntregasQuedanAsignadasAlCamionYElCamionQuedaComprometido() {
        Camion camion = camion(1);
        Entrega entrega = entrega(1, 10);

        planificador.registrarPlanExterno(plan(ruta(1, null, List.of(1))));

        assertThat(entrega.getEstadoEntrega()).isEqualTo(EstadoEntrega.ASIGNADA_A_RUTA);
        assertThat(entrega.getCamionEntrega()).isSameAs(camion);
        assertThat(camion.getEstadoCamion()).isEqualTo(EstadoCamion.ASIGNADO);
    }

    @Test
    void sinChoferLaRutaQuedaSinChoferAsignado() {
        camion(1);
        entrega(1, 10);

        List<Ruta> rutas = planificador.registrarPlanExterno(plan(ruta(1, null, List.of(1))));

        assertThat(rutas.get(0).getChofer()).isNull();
        verifyNoInteractions(choferService);
    }

    @Test
    void cadaRutaDelPlanUsaSuPropioCamion() {
        Camion camionUno = camion(1);
        Camion camionDos = camion(2);
        Entrega paraUno = entrega(1, 10);
        Entrega paraDos = entrega(2, 20);

        List<Ruta> rutas = planificador.registrarPlanExterno(plan(
                ruta(1, null, List.of(1)),
                ruta(2, null, List.of(2))));

        assertThat(rutas).hasSize(2);
        assertThat(paraUno.getCamionEntrega()).isSameAs(camionUno);
        assertThat(paraDos.getCamionEntrega()).isSameAs(camionDos);
    }

    @Test
    void unaEntregaReplanificableTambienSePuedeAsignar() {
        camion(1);
        Entrega entrega = entrega(1, 10);
        entrega.cambiarEstado(EstadoEntrega.REPLANIFICABLE);

        planificador.registrarPlanExterno(plan(ruta(1, null, List.of(1))));

        assertThat(entrega.getEstadoEntrega()).isEqualTo(EstadoEntrega.ASIGNADA_A_RUTA);
        verify(gestorEventos).crearEvento(TipoEvento.RUTA_PLANIFICADA, entrega);
    }

    @Test
    void unaEntregaQueYaNoEstaDisponibleRechazaElPlanSinRegistrarNada() {
        camion(1);
        Entrega disponible = entrega(1, 10);
        Entrega enTraslado = entrega(2, 10);
        enTraslado.cambiarEstado(EstadoEntrega.EN_TRASLADO);

        assertThatThrownBy(() -> planificador.registrarPlanExterno(plan(ruta(1, null, List.of(1, 2)))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no está disponible para planificar");

        assertThat(disponible.getEstadoEntrega()).isEqualTo(EstadoEntrega.PENDIENTE);
        assertThat(enTraslado.getEstadoEntrega()).isEqualTo(EstadoEntrega.EN_TRASLADO);
        verify(gestorRutas, never()).registrarRutaExterna(any(), any(), any());
        verifyNoInteractions(gestorEventos);
    }

    @Test
    void siFallaLaUltimaRutaNoQuedaRegistradaNingunaDelPlan() {
        Camion camionUno = camion(1);
        Camion camionDos = camion(2);
        Entrega deLaPrimeraRuta = entrega(1, 10);
        Entrega enTraslado = entrega(2, 20);
        enTraslado.cambiarEstado(EstadoEntrega.EN_TRASLADO);

        assertThatThrownBy(() -> planificador.registrarPlanExterno(plan(
                ruta(1, null, List.of(1)),
                ruta(2, null, List.of(2)))))
                .isInstanceOf(IllegalStateException.class);

        verify(gestorRutas, never()).registrarRutaExterna(any(), any(), any());
        verifyNoInteractions(gestorEventos);
        assertThat(deLaPrimeraRuta.getEstadoEntrega()).isEqualTo(EstadoEntrega.PENDIENTE);
        assertThat(camionUno.getEstadoCamion()).isEqualTo(EstadoCamion.DISPONIBLE);
        assertThat(camionDos.getEstadoCamion()).isEqualTo(EstadoCamion.DISPONIBLE);
    }

    @Test
    void unaEntregaRepetidaEnElPlanSeRechazaSinRegistrarNada() {
        camion(1);
        camion(2);
        Entrega entrega = entrega(1, 10);

        assertThatThrownBy(() -> planificador.registrarPlanExterno(plan(
                ruta(1, null, List.of(1)),
                ruta(2, null, List.of(1)))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("más de una vez");

        verify(gestorRutas, never()).registrarRutaExterna(any(), any(), any());
        verifyNoInteractions(gestorEventos);
        assertThat(entrega.getEstadoEntrega()).isEqualTo(EstadoEntrega.PENDIENTE);
    }
}
