package ar.edu.utn.frba.dds.donaciones.seguridad;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frba.dds.donaciones.controller.DonacionesGraphqlController;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PaginaDTO;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import ar.edu.utn.frba.dds.donaciones.service.NecesidadService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.graphql.GraphQlAutoConfiguration;
import org.springframework.boot.autoconfigure.graphql.servlet.GraphQlWebMvcAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * POST /graphql con la seguridad habilitada y la SeguridadApiConfig real. El filtro por URL deja
 * pasar solo a ADMIN y DONANTE (sin token 401, otros roles 403); qué consulta puede ejecutar cada
 * uno lo decide el resolver y se prueba en DonacionesGraphqlControllerTest.
 * Los datos de la respuesta también se prueban ahí, sin HTTP; acá, cuando la seguridad deja pasar,
 * se controla que la respuesta llegue con 200 y que el cuerpo distinga la consulta permitida de la
 * rechazada por rol. Ojo: sobre MockMvc esta ejecución termina de forma sincrónica, así que no hay
 * respuesta asincrónica que esperar (asyncStarted nunca se cumple) y el verify no necesita timeout.
 */
@WebMvcTest(controllers = DonacionesGraphqlController.class, properties = "donatrack.seguridad.habilitada=true")
@Import({SeguridadApiConfig.class, ar.edu.utn.frba.dds.donaciones.graphql.CostoGraphqlConfig.class})
@ImportAutoConfiguration({GraphQlAutoConfiguration.class, GraphQlWebMvcAutoConfiguration.class})
class GraphqlAutorizacionTest {

    private static final String CONSULTA = "{\"query\":\"{ donaciones { totalElements } }\"}";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    ConsultaAdministracionService consultas;

    // Lo pide el constructor de DonacionesGraphqlController; estas pruebas no lo usan.
    @MockitoBean
    NecesidadService necesidades;

    // Lo pide SeguridadApiConfig.filtroApi; no se usa en /graphql.
    @MockitoBean
    PropiedadRecursos propiedad;

    @Test
    void sinTokenDevuelve401() throws Exception {
        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON).content(CONSULTA))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(consultas);
    }

    /**
     * DONANTE pasa el filtro por URL (lo necesita misDonaciones), pero cada resolver exige su rol:
     * "donaciones" es solo ADMIN, y el controller no llega a consultar nada.
     */
    @Test
    void unDonantePasaElFiltroPeroNoPuedeEjecutarUnaConsultaDeAdmin() throws Exception {
        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON).content(CONSULTA)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DONANTE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].extensions.classification").value("FORBIDDEN"))
                .andExpect(jsonPath("$.errors[0].message").value("Esta consulta es solo para administradores"));

        verifyNoInteractions(consultas);
    }

    @Test
    void unDonanteConsultaSusDonacionesConSuClaimDonanteId() throws Exception {
        when(consultas.donaciones(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new PaginaDTO<>(List.<DonacionDTO>of(), 0, 0, 0));

        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"{ misDonaciones { totalElements } }\"}")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_DONANTE"))
                                .jwt(token -> token.claim("donante_id", 3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.data.misDonaciones.totalElements").value(0));

        verify(consultas).donaciones("", null, null, null, 3L, null, 0, 20);
    }

    @Test
    void unaBeneficiariaDevuelve403() throws Exception {
        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON).content(CONSULTA)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_BENEFICIARIA"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(consultas);
    }

    @Test
    void unaCuentaDeServicioDevuelve403() throws Exception {
        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON).content(CONSULTA)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_SERVICIO"))))
                .andExpect(status().isForbidden());

        verifyNoInteractions(consultas);
    }

    @Test
    void unAdminPasaLaSeguridadYLlegaALaConsulta() throws Exception {
        when(consultas.donaciones(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new PaginaDTO<>(List.<DonacionDTO>of(), 0, 0, 0));

        mvc.perform(post("/graphql").contentType(MediaType.APPLICATION_JSON).content(CONSULTA)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.data.donaciones.totalElements").value(0));

        verify(consultas).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void rechazaCostoExcesivoPorHttpAntesDeConsultarAunqueSeaAdmin() throws Exception {
        String campos = java.util.stream.IntStream.range(0, 30)
                .mapToObj(i -> "d" + i + ":donaciones{totalElements}")
                .collect(java.util.stream.Collectors.joining(" "));
        mvc.perform(post("/graphql").with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"query\":\"{" + campos + "}\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errors[0].extensions.code").value("QUERY_COST_LIMIT_EXCEEDED"));
        verifyNoInteractions(consultas, necesidades);
    }
}
