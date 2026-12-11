package ar.edu.utn.frba.dds.logistica.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frba.dds.logistica.exception.GlobalExceptionHandler;
import ar.edu.utn.frba.dds.logistica.service.PlanificadorService;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

// URL de callback del planificador externo de rutas: POST /api/planificador/callback.
class PlanificadorCallbackControllerTest {

    private final PlanificadorService servicio = mock(PlanificadorService.class);
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        mvc = MockMvcBuilders.standaloneSetup(new PlanificadorController(servicio))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private void enviar(String cuerpo, org.springframework.test.web.servlet.ResultMatcher esperado) throws Exception {
        mvc.perform(post("/api/planificador/callback").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(esperado);
    }

    @Test
    void unPlanValidoSeRegistraYDevuelveLasRutas() throws Exception {
        when(servicio.registrarPlanExterno(any())).thenReturn(List.of());

        mvc.perform(post("/api/planificador/callback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rutas\":[{\"idCamion\":1,\"idChofer\":1,\"paradas\":[{\"entregasIds\":[1,2]}]}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());

        verify(servicio).registrarPlanExterno(any());
    }

    @Test
    void unPlanSinRutasEsUn400YNoLlegaAlServicio() throws Exception {
        enviar("{\"rutas\":[]}", status().isBadRequest());

        verifyNoInteractions(servicio);
    }

    @Test
    void unaRutaSinCamionEsUn400YNoLlegaAlServicio() throws Exception {
        enviar("{\"rutas\":[{\"paradas\":[{\"entregasIds\":[1]}]}]}", status().isBadRequest());

        verifyNoInteractions(servicio);
    }

    @Test
    void unaRutaSinParadasEsUn400YNoLlegaAlServicio() throws Exception {
        enviar("{\"rutas\":[{\"idCamion\":1,\"paradas\":[]}]}", status().isBadRequest());

        verifyNoInteractions(servicio);
    }

    @Test
    void unaEntregaQueYaNoEstaDisponibleEsUn409() throws Exception {
        when(servicio.registrarPlanExterno(any()))
                .thenThrow(new IllegalStateException("La entrega 2 no está disponible para planificar"));

        enviar("{\"rutas\":[{\"idCamion\":1,\"paradas\":[{\"entregasIds\":[2]}]}]}", status().isConflict());
    }

    @Test
    void unaEntregaRepetidaEnElPlanEsUn400() throws Exception {
        when(servicio.registrarPlanExterno(any()))
                .thenThrow(new IllegalArgumentException("La entrega 1 aparece más de una vez en el plan"));

        enviar("{\"rutas\":[{\"idCamion\":1,\"paradas\":[{\"entregasIds\":[1,1]}]}]}", status().isBadRequest());
    }

    @Test
    void unaEntregaOUnCamionInexistenteEsUn404() throws Exception {
        when(servicio.registrarPlanExterno(any()))
                .thenThrow(new NoSuchElementException("No existe el camión 99"));

        enviar("{\"rutas\":[{\"idCamion\":99,\"paradas\":[{\"entregasIds\":[1]}]}]}", status().isNotFound());
    }
}
