package ar.edu.utn.frba.dds.donaciones.controller;

import ar.edu.utn.frba.dds.donaciones.dto.DonacionPendienteDTO;
import ar.edu.utn.frba.dds.donaciones.exception.GlobalExceptionHandler;
import ar.edu.utn.frba.dds.donaciones.integracion.LogisticaBroker;
import ar.edu.utn.frba.dds.donaciones.scheduler.EnvioLogisticaScheduler;
import ar.edu.utn.frba.dds.donaciones.scheduler.EventosLogisticaScheduler;
import ar.edu.utn.frba.dds.donaciones.service.DonacionService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LogisticaIntegracionControllerTest {
    @Test
    void elFalloDelBrokerDevuelveUnErrorHttpEnLugarDeConfirmarElEnvio() throws Exception {
        var donaciones = mock(DonacionService.class);
        var broker = mock(LogisticaBroker.class);
        var lote = List.of(new DonacionPendienteDTO());
        when(donaciones.obtenerPendientes(0, 100)).thenReturn(lote);
        doThrow(new IllegalStateException("Proveedor no disponible")).when(broker).enviarLote(lote);
        var controller = new LogisticaIntegracionController(new EnvioLogisticaScheduler(donaciones, broker),
                mock(EventosLogisticaScheduler.class));
        var mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        mvc.perform(post("/api/logistica/enviar-pendientes"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error", containsString("No se pudo enviar el lote a Logística")));
        verify(donaciones, times(1)).obtenerPendientes(0, 100);
        verifyNoMoreInteractions(donaciones);
    }
}
