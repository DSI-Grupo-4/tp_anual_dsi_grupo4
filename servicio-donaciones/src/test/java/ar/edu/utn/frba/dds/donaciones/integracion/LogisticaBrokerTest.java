package ar.edu.utn.frba.dds.donaciones.integracion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frba.dds.donaciones.client.LogisticaClient;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionPendienteDTO;
import ar.edu.utn.frba.dds.donaciones.dto.EventoLogisticoDTO;
import ar.edu.utn.frba.dds.donaciones.integracion.LogisticaBroker.EstrategiaSeleccion;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class LogisticaBrokerTest {

    private final LogisticaClient propia = proveedor("PROPIA");
    private final LogisticaClient alternativa = proveedor("ALTERNATIVA");
    private final List<DonacionPendienteDTO> lote = List.of(new DonacionPendienteDTO());

    private static LogisticaClient proveedor(String nombre) {
        LogisticaClient cliente = mock(LogisticaClient.class);
        when(cliente.getNombre()).thenReturn(nombre);
        return cliente;
    }

    private static EventoLogisticoDTO evento() {
        EventoLogisticoDTO evento = new EventoLogisticoDTO();
        evento.setIdEvento(UUID.randomUUID());
        evento.setTipoEvento("RUTA_PLANIFICADA");
        return evento;
    }

    private LogisticaBroker broker(EstrategiaSeleccion estrategia) {
        return new LogisticaBroker(List.of(propia, alternativa), estrategia);
    }

    @Test
    void sinProveedoresNoSePuedeCrearElBroker() {
        assertThatThrownBy(() -> new LogisticaBroker(List.of(), EstrategiaSeleccion.FAILOVER))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void failoverEnviaSiempreAlProveedorPropioMientrasResponda() {
        LogisticaBroker broker = broker(EstrategiaSeleccion.FAILOVER);

        broker.enviarLote(lote);
        broker.enviarLote(lote);

        verify(propia, times(2)).enviarLote(lote);
        verify(alternativa, never()).enviarLote(any());
    }

    @Test
    void failoverPasaAlProveedorAlternativoSiElPropioFalla() {
        doThrow(new RuntimeException("propia caída")).when(propia).enviarLote(any());

        broker(EstrategiaSeleccion.FAILOVER).enviarLote(lote);

        verify(propia).enviarLote(lote);
        verify(alternativa).enviarLote(lote);
    }

    @Test
    void roundRobinAlternaElProveedorEnCadaEnvio() {
        LogisticaBroker broker = broker(EstrategiaSeleccion.ROUND_ROBIN);

        broker.enviarLote(lote);
        broker.enviarLote(lote);
        broker.enviarLote(lote);

        InOrder orden = inOrder(propia, alternativa);
        orden.verify(propia).enviarLote(lote);
        orden.verify(alternativa).enviarLote(lote);
        orden.verify(propia).enviarLote(lote);
        verify(propia, times(2)).enviarLote(lote);
        verify(alternativa, times(1)).enviarLote(lote);
    }

    @Test
    void roundRobinRecurreAlOtroProveedorSiElElegidoFalla() {
        doThrow(new RuntimeException("propia caída")).when(propia).enviarLote(any());

        broker(EstrategiaSeleccion.ROUND_ROBIN).enviarLote(lote);

        verify(alternativa).enviarLote(lote);
    }

    @Test
    void siNingunProveedorRecibeElLoteSeInformaConElUltimoError() {
        doThrow(new RuntimeException("propia caída")).when(propia).enviarLote(any());
        doThrow(new RuntimeException("alternativa caída")).when(alternativa).enviarLote(any());

        assertThatThrownBy(() -> broker(EstrategiaSeleccion.FAILOVER).enviarLote(lote))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Ningun proveedor logistico")
                .hasRootCauseMessage("alternativa caída");
    }

    @Test
    void juntaLosEventosDeAmbosProveedores() {
        EventoLogisticoDTO dePropia = evento();
        EventoLogisticoDTO deAlternativa = evento();
        when(propia.obtenerEventosNoPublicados()).thenReturn(List.of(dePropia));
        when(alternativa.obtenerEventosNoPublicados()).thenReturn(List.of(deAlternativa));

        List<EventoLogisticoDTO> eventos = broker(EstrategiaSeleccion.FAILOVER).obtenerEventosNoPublicados();

        assertThat(eventos).containsExactly(dePropia, deAlternativa);
    }

    @Test
    void unProveedorCaidoNoImpideLeerLosEventosDelOtro() {
        EventoLogisticoDTO deAlternativa = evento();
        when(propia.obtenerEventosNoPublicados()).thenThrow(new RuntimeException("propia caída"));
        when(alternativa.obtenerEventosNoPublicados()).thenReturn(List.of(deAlternativa));

        List<EventoLogisticoDTO> eventos = broker(EstrategiaSeleccion.FAILOVER).obtenerEventosNoPublicados();

        assertThat(eventos).containsExactly(deAlternativa);
    }

    @Test
    void cadaEventoSeConfirmaEnElProveedorQueLoPublico() {
        EventoLogisticoDTO dePropia = evento();
        EventoLogisticoDTO deAlternativa = evento();
        when(propia.obtenerEventosNoPublicados()).thenReturn(List.of(dePropia));
        when(alternativa.obtenerEventosNoPublicados()).thenReturn(List.of(deAlternativa));
        LogisticaBroker broker = broker(EstrategiaSeleccion.FAILOVER);
        broker.obtenerEventosNoPublicados();

        broker.marcarPublicado(deAlternativa.getIdEvento());
        broker.marcarPublicado(dePropia.getIdEvento());

        verify(alternativa).marcarPublicado(deAlternativa.getIdEvento());
        verify(alternativa, never()).marcarPublicado(dePropia.getIdEvento());
        verify(propia).marcarPublicado(dePropia.getIdEvento());
        verify(propia, never()).marcarPublicado(deAlternativa.getIdEvento());
    }

    @Test
    void unFalloAlConfirmarUnEventoNoInterrumpeElProceso() {
        EventoLogisticoDTO dePropia = evento();
        when(propia.obtenerEventosNoPublicados()).thenReturn(List.of(dePropia));
        doThrow(new RuntimeException("propia caída")).when(propia).marcarPublicado(any());
        LogisticaBroker broker = broker(EstrategiaSeleccion.FAILOVER);
        broker.obtenerEventosNoPublicados();

        assertThatCode(() -> broker.marcarPublicado(dePropia.getIdEvento())).doesNotThrowAnyException();
    }

    @Test
    void losCamionesSoloSeConsultanAlProveedorPropio() {
        LogisticaBroker broker = broker(EstrategiaSeleccion.ROUND_ROBIN);

        broker.camionesDe(List.of(1, 2));

        verify(propia).camiones(List.of(1, 2));
        verify(alternativa, never()).camiones(any());
    }

    @Test
    void sinDonacionesNoSeConsultaNingunCamion() {
        assertThat(broker(EstrategiaSeleccion.FAILOVER).camionesDe(List.of())).isEmpty();

        verify(propia, never()).camiones(any());
        verify(alternativa, never()).camiones(any());
    }
}
