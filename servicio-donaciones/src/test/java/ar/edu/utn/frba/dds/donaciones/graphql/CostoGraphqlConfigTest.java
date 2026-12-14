package ar.edu.utn.frba.dds.donaciones.graphql;

import ar.edu.utn.frba.dds.donaciones.controller.DonacionesGraphqlController;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import ar.edu.utn.frba.dds.donaciones.service.NecesidadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.graphql.GraphQlTest;
import org.springframework.context.annotation.Import;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.verifyNoInteractions;

@GraphQlTest(controllers = DonacionesGraphqlController.class,
        properties = "donatrack.graphql.max-query-cost=119")
@Import(CostoGraphqlConfig.class)
class CostoGraphqlConfigTest {
    @Autowired GraphQlTester graphQl;
    @MockitoBean ConsultaAdministracionService consultas;
    @MockitoBean NecesidadService necesidades;

    @Test
    void permiteConfigurarElPresupuesto() {
        graphQl.document("{ donaciones { totalElements } }").execute().errors()
                .satisfy(errores -> assertThat(errores.get(0).getExtensions())
                        .containsEntry("code", "QUERY_COST_LIMIT_EXCEEDED")
                        .containsEntry("maxCost", 119));
        verifyNoInteractions(consultas, necesidades);
    }

    @Test
    void rechazaUnaConfiguracionSinPresupuesto() {
        assertThatIllegalArgumentException().isThrownBy(() -> new CostoGraphqlConfig().limiteCostoGraphql(0));
    }
}
