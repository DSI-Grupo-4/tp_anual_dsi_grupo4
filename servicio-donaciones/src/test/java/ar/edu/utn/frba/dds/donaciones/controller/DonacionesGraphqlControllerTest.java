package ar.edu.utn.frba.dds.donaciones.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frba.dds.donaciones.domain.categorias.Categoria;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.Subcategoria;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.UnidadMedida;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EstadoTrack;
import ar.edu.utn.frba.dds.donaciones.domain.necesidades.Periodicidad;
import ar.edu.utn.frba.dds.donaciones.domain.personas.TipoOrganizacion;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.EntidadBeneficiariaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.NecesidadDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PaginaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PersonaJuridicaDTO;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import ar.edu.utn.frba.dds.donaciones.service.NecesidadService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.graphql.GraphQlTest;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.graphql.test.tester.GraphQlTester;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Pruebas de las consultas GraphQL (donaciones, misDonaciones, entidadesBeneficiarias) sin HTTP
 * ni filtro de seguridad (slice @GraphQlTest). Los roles se simulan poniendo un JwtAuthenticationToken
 * en el SecurityContext, que es lo que lee el controller; el filtro por URL se prueba en
 * GraphqlAutorizacionTest. La consulta real a la base ya está cubierta por AdministracionPersistenciaTest.
 */
@org.springframework.context.annotation.Import(ar.edu.utn.frba.dds.donaciones.graphql.CostoGraphqlConfig.class)
@GraphQlTest(DonacionesGraphqlController.class)
class DonacionesGraphqlControllerTest {

    @Autowired
    GraphQlTester graphQl;

    @MockitoBean
    ConsultaAdministracionService consultas;

    @MockitoBean
    NecesidadService necesidades;

    @AfterEach
    void limpiarSeguridad() {
        SecurityContextHolder.clearContext();
    }

    /** Simula un token ya validado por el filtro: roles de Keycloak y, opcionalmente, el claim donante_id. */
    private void autenticarComo(Long donanteId, String... roles) {
        Jwt.Builder jwt = Jwt.withTokenValue("token").header("alg", "none").claim("sub", "usuario");
        if (donanteId != null) {
            jwt.claim("donante_id", donanteId);
        }
        var autoridades = Arrays.stream(roles).map(rol -> new SimpleGrantedAuthority("ROLE_" + rol)).toList();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt.build(), autoridades));
    }

    private DonacionDTO donacion() {
        var d = new DonacionDTO();
        d.setId(7L);
        d.setFechaCreacion(LocalDateTime.of(2026, 11, 1, 10, 30));
        d.setDonanteId(3L);
        d.setEntidadBeneficiariaId(4L);
        d.setDescripcionItem("Arroz largo fino");
        d.setCantidadAsignada(new BigDecimal("2.5"));
        d.setCategoria(Categoria.ALIMENTOS);
        d.setSubcategoria(Subcategoria.ARROZ);
        d.setUnidadMedida(UnidadMedida.KILOGRAMO);
        d.setEstadoActual(EstadoTrack.ENTREGADA);
        d.setPesoKg(99);
        return d;
    }

    private void devuelveUnaDonacion() {
        when(consultas.donaciones(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new PaginaDTO<>(List.of(donacion()), 1, 1, 0));
    }

    @Test
    void filtrosCombinadosSePasanALaConsultaExistente() {
        devuelveUnaDonacion();

        graphQl.document("""
                { donaciones(estado: ENTREGADA, categoria: ALIMENTOS, subcategoria: ARROZ) {
                    totalElements content { id estadoActual categoria subcategoria } } }
                """)
                .execute()
                .path("donaciones.totalElements").entity(Long.class).isEqualTo(1L)
                .path("donaciones.content[0].id").entity(String.class).isEqualTo("7")
                .path("donaciones.content[0].estadoActual").entity(String.class).isEqualTo("ENTREGADA")
                .path("donaciones.content[0].categoria").entity(String.class).isEqualTo("ALIMENTOS")
                .path("donaciones.content[0].subcategoria").entity(String.class).isEqualTo("ARROZ");

        // Sin q, ni donante, ni entidad; página 0 y tamaño 20 por defecto.
        verify(consultas).donaciones("", EstadoTrack.ENTREGADA, Categoria.ALIMENTOS, Subcategoria.ARROZ, null, null, 0, 20);
    }

    @Test
    void conUnSoloFiltroLosDemasQuedanSinAplicar() {
        devuelveUnaDonacion();

        graphQl.document("{ donaciones(categoria: MOBILIARIO) { totalElements } }").execute()
                .path("donaciones.totalElements").entity(Long.class).isEqualTo(1L);

        verify(consultas).donaciones("", null, Categoria.MOBILIARIO, null, null, null, 0, 20);
    }

    @Test
    void sinFiltrosUsaLaPaginacionPorDefecto() {
        devuelveUnaDonacion();

        graphQl.document("{ donaciones { number totalPages } }").execute()
                .path("donaciones.number").entity(Integer.class).isEqualTo(0)
                .path("donaciones.totalPages").entity(Integer.class).isEqualTo(1);

        verify(consultas).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void laPaginacionSePasaTalCualAlServicio() {
        devuelveUnaDonacion();

        graphQl.document("{ donaciones(page: 2, size: 5) { number } }").execute();

        verify(consultas).donaciones("", null, null, null, null, null, 2, 5);
    }

    @Test
    void soloDevuelveLosCamposPedidos() {
        devuelveUnaDonacion();

        graphQl.document("{ donaciones { content { id estadoActual } } }").execute()
                .path("donaciones.content[0]").entity(Map.class)
                .satisfies(campos -> assertThat(campos.keySet()).containsExactlyInAnyOrder("id", "estadoActual"));
    }

    @Test
    void sePuedenPedirTodosLosCamposDelEsquema() {
        devuelveUnaDonacion();

        graphQl.document("""
                { donaciones { content { id fechaCreacion donanteId entidadBeneficiariaId descripcionItem
                    cantidadAsignada categoria subcategoria unidadMedida estadoActual } } }
                """).execute()
                .path("donaciones.content[0].descripcionItem").entity(String.class).isEqualTo("Arroz largo fino")
                .path("donaciones.content[0].cantidadAsignada").entity(Double.class).isEqualTo(2.5)
                .path("donaciones.content[0].unidadMedida").entity(String.class).isEqualTo("KILOGRAMO")
                .path("donaciones.content[0].donanteId").entity(String.class).isEqualTo("3")
                .path("donaciones.content[0].fechaCreacion").entity(String.class).isEqualTo("2026-11-01T10:30");
    }

    @Test
    void noExponeCamposQueNoEstanEnElEsquema() {
        devuelveUnaDonacion();

        // pesoKg existe en DonacionDTO pero se dejó afuera del esquema a propósito.
        graphQl.document("{ donaciones { content { pesoKg } } }").execute()
                .errors().satisfy(errores -> assertThat(errores).isNotEmpty());
    }

    @Test
    void unEnumInexistenteSeRechazaSinLlegarAlServicio() {
        graphQl.document("{ donaciones(estado: INVENTADO) { totalElements } }").execute()
                .errors().satisfy(errores -> assertThat(errores).isNotEmpty());

        verifyNoInteractions(consultas);
    }

    /**
     * Un tamaño de página fuera de rango no puede volver como INTERNAL_ERROR sin mensaje: el
     * servicio lo rechaza (tamaño entre 1 y 100) y el handler lo traduce a BAD_REQUEST, igual que
     * el 400 del REST. Acá el servicio está mockeado, así que lo que se prueba es esa traducción.
     */
    @Test
    void unTamanoDePaginaFueraDeRangoEsBadRequest() {
        autenticarComo(null, "ADMIN");
        when(consultas.donaciones(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new IllegalArgumentException("Página inválida; tamaño entre 1 y 100"));

        graphQl.document("{ donaciones(size: 500) { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.BAD_REQUEST
                        && "Página inválida; tamaño entre 1 y 100".equals(e.getMessage()))
                .verify();
    }

    // ---------- donaciones: ahora el rol ADMIN se exige en el resolver ----------

    @Test
    void donacionesConTokenDeAdminFunciona() {
        autenticarComo(null, "ADMIN");
        devuelveUnaDonacion();

        graphQl.document("{ donaciones { totalElements } }").execute()
                .path("donaciones.totalElements").entity(Long.class).isEqualTo(1L);
    }

    @Test
    void donacionesConTokenDeDonanteEsFORBIDDEN() {
        autenticarComo(3L, "DONANTE");

        graphQl.document("{ donaciones { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
    }

    // ---------- misDonaciones ----------

    @Test
    void misDonacionesUsaElDonanteDelTokenYLosFiltros() {
        autenticarComo(3L, "DONANTE");
        devuelveUnaDonacion();

        graphQl.document("""
                { misDonaciones(estado: ENTREGADA, subcategoria: ARROZ) { totalElements content { id estadoActual } } }
                """)
                .execute()
                .path("misDonaciones.content[0].id").entity(String.class).isEqualTo("7")
                .path("misDonaciones.totalElements").entity(Long.class).isEqualTo(1L);

        // donanteId = 3 sale del claim; entidad sin filtrar.
        verify(consultas).donaciones("", EstadoTrack.ENTREGADA, null, Subcategoria.ARROZ, 3L, null, 0, 20);
    }

    @Test
    void misDonacionesNoAceptaUnDonanteIndicadoPorElCliente() {
        autenticarComo(3L, "DONANTE");

        graphQl.document("{ misDonaciones(donanteId: 99) { totalElements } }").execute()
                .errors().satisfy(errores -> assertThat(errores).isNotEmpty());

        verifyNoInteractions(consultas);
    }

    @Test
    void misDonacionesDevuelveSoloLosCamposPedidos() {
        autenticarComo(3L, "DONANTE");
        devuelveUnaDonacion();

        graphQl.document("{ misDonaciones { content { id categoria } } }").execute()
                .path("misDonaciones.content[0]").entity(Map.class)
                .satisfies(campos -> assertThat(campos.keySet()).containsExactlyInAnyOrder("id", "categoria"));
    }

    @Test
    void misDonacionesSinTokenEsFORBIDDEN() {
        graphQl.document("{ misDonaciones { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
    }

    @Test
    void misDonacionesConTokenDeAdminSinDonanteEsFORBIDDEN() {
        autenticarComo(null, "ADMIN");

        graphQl.document("{ misDonaciones { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
    }

    @Test
    void misDonacionesDeUnDonanteSinClaimDonanteIdEsFORBIDDEN() {
        autenticarComo(null, "DONANTE");

        graphQl.document("{ misDonaciones { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
    }

    @Test
    void misDonacionesConElClaimDeUnaBeneficiariaEsFORBIDDEN() {
        autenticarComo(3L, "BENEFICIARIA");

        graphQl.document("{ misDonaciones { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
    }

    // ---------- entidadesBeneficiarias ----------

    private EntidadBeneficiariaDTO entidad(long id, String razonSocial) {
        var persona = new PersonaJuridicaDTO();
        persona.setRazonSocial(razonSocial);
        persona.setTipo(TipoOrganizacion.ONG);
        persona.setRubro("Asistencia alimentaria");
        var e = new EntidadBeneficiariaDTO();
        e.setId(id);
        e.setActiva(true);
        e.setDescripcion("Comedor comunitario");
        e.setPersonaJuridica(persona);
        return e;
    }

    private NecesidadDTO necesidad(long id, String descripcion) {
        var n = new NecesidadDTO();
        n.setId(id);
        n.setTipo("RECURRENTE");
        n.setDescripcion(descripcion);
        n.setSubcategoria(Subcategoria.ARROZ);
        n.setUnidadMedida(UnidadMedida.KILOGRAMO);
        n.setCantidadRequerida(new BigDecimal("50"));
        n.setCantidadRecibida(BigDecimal.ZERO);
        n.setSatisfecha(false);
        n.setPeriodicidad(Periodicidad.SEMANAL);
        return n;
    }

    private void devuelveDosEntidades() {
        when(consultas.entidades(any(), any(), anyInt(), anyInt()))
                .thenReturn(new PaginaDTO<>(List.of(entidad(1, "Comedor Uno"), entidad(2, "Comedor Dos")), 2, 1, 0));
    }

    @Test
    void entidadesPasaLosFiltrosAlServicioExistente() {
        autenticarComo(null, "ADMIN");
        devuelveDosEntidades();

        graphQl.document("{ entidadesBeneficiarias(q: \"comedor\", activa: true, page: 1, size: 5) { totalElements } }")
                .execute().path("entidadesBeneficiarias.totalElements").entity(Long.class).isEqualTo(2L);

        verify(consultas).entidades("comedor", true, 1, 5);
    }

    @Test
    void entidadesSinFiltrosNoAplicaNingunoYUsaLaPaginacionPorDefecto() {
        autenticarComo(null, "ADMIN");
        devuelveDosEntidades();

        graphQl.document("{ entidadesBeneficiarias { number } }").execute();

        verify(consultas).entidades("", null, 0, 20);
    }

    @Test
    void entidadesDevuelveSoloLosCamposPedidosYNoConsultaNecesidades() {
        autenticarComo(null, "ADMIN");
        devuelveDosEntidades();

        graphQl.document("{ entidadesBeneficiarias { content { id personaJuridica { razonSocial } } } }").execute()
                .path("entidadesBeneficiarias.content[0]").entity(Map.class)
                .satisfies(campos -> assertThat(campos.keySet()).containsExactlyInAnyOrder("id", "personaJuridica"))
                .path("entidadesBeneficiarias.content[1].personaJuridica.razonSocial").entity(String.class)
                .isEqualTo("Comedor Dos");

        // Sin el campo "necesidades" en la consulta no se toca el servicio de necesidades.
        verifyNoInteractions(necesidades);
    }

    @Test
    void entidadesNoExponeContactosNiRepresentantes() {
        autenticarComo(null, "ADMIN");

        graphQl.document("{ entidadesBeneficiarias { content { personaJuridica { mediosContacto { valor } } } } }")
                .execute().errors().satisfy(errores -> assertThat(errores).isNotEmpty());
        graphQl.document("{ entidadesBeneficiarias { content { personaJuridica { representantes { nombre } } } } }")
                .execute().errors().satisfy(errores -> assertThat(errores).isNotEmpty());
        graphQl.document("{ entidadesBeneficiarias { content { direccion { calle } } } }")
                .execute().errors().satisfy(errores -> assertThat(errores).isNotEmpty());

        verifyNoInteractions(consultas);
    }

    @Test
    void lasNecesidadesDeTodasLasEntidadesSePidenEnUnaSolaConsulta() {
        autenticarComo(null, "ADMIN");
        devuelveDosEntidades();
        when(necesidades.obtenerPorEntidades(any())).thenReturn(Map.of(1L, List.of(necesidad(10, "Arroz"), necesidad(11, "Fideos"))));

        graphQl.document("""
                { entidadesBeneficiarias { content { id necesidades { id descripcion } } } }
                """).execute()
                .path("entidadesBeneficiarias.content[0].necesidades").entityList(Map.class).hasSize(2)
                .path("entidadesBeneficiarias.content[0].necesidades[0]").entity(Map.class)
                .satisfies(campos -> assertThat(campos.keySet()).containsExactlyInAnyOrder("id", "descripcion"))
                // La entidad 2 no tiene necesidades: lista vacía, no null.
                .path("entidadesBeneficiarias.content[1].necesidades").entityList(Map.class).hasSize(0);

        // Una sola llamada con los ids de las dos entidades, y nunca la de una entidad por vez.
        verify(necesidades, times(1)).obtenerPorEntidades(List.of(1L, 2L));
        verify(necesidades, never()).obtenerPorEntidad(any());
    }

    @Test
    void entidadesConTokenDeDonanteEsFORBIDDEN() {
        autenticarComo(3L, "DONANTE");

        graphQl.document("{ entidadesBeneficiarias { totalElements } }").execute()
                .errors().expect(e -> e.getErrorType() == ErrorType.FORBIDDEN).verify();

        verifyNoInteractions(consultas);
        verifyNoInteractions(necesidades);
    }

    @Test
    void entidadesConTokenDeAdminFunciona() {
        autenticarComo(null, "ADMIN");
        devuelveDosEntidades();

        graphQl.document("{ entidadesBeneficiarias { totalElements } }").execute()
                .path("entidadesBeneficiarias.totalElements").entity(Long.class).isEqualTo(2L);
    }

    @Test
    void unaPaginaInvalidaSeInformaComoBadRequestConElMensajeDelServicio() {
        when(consultas.donaciones(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new IllegalArgumentException("Página inválida; tamaño entre 1 y 100"));

        graphQl.document("{ donaciones(size: 5000) { totalElements } }").execute()
                .errors()
                .expect(e -> e.getErrorType() == ErrorType.BAD_REQUEST
                        && "Página inválida; tamaño entre 1 y 100".equals(e.getMessage()))
                .verify();
    }

    private String aliases(int cantidad, String argumentos, String seleccion) {
        return java.util.stream.IntStream.range(0, cantidad)
                .mapToObj(i -> "d" + i + ": donaciones" + argumentos + " { " + seleccion + " }")
                .collect(java.util.stream.Collectors.joining(" "));
    }

    @Test
    void aceptaElPresupuestoExacto() {
        devuelveUnaDonacion();
        // 25 * (100 + 20 * 1) = 3000.
        graphQl.document("{ " + aliases(25, "", "totalElements") + " }").execute()
                .errors().verify();
        verify(consultas, times(25)).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void rechazaAliasesQueSuperanElPresupuestoAntesDeConsultar() {
        graphQl.document("{ " + aliases(26, "", "totalElements") + " }").execute()
                .errors().satisfy(errores -> {
                    assertThat(errores).hasSize(1);
                    assertThat(errores.get(0).getExtensions()).containsEntry("code", "QUERY_COST_LIMIT_EXCEEDED");
                });
        verifyNoInteractions(consultas, necesidades);
    }

    @Test
    void losFragmentosNoEvitanElLimite() {
        graphQl.document("{ " + aliases(26, "", "...campos")
                        + " } fragment campos on PaginaDonaciones { totalElements }").execute()
                .errors().satisfy(errores -> assertThat(errores.get(0).getExtensions()).as(errores.toString())
                        .containsEntry("code", "QUERY_COST_LIMIT_EXCEEDED"));
        verifyNoInteractions(consultas, necesidades);
    }

    @Test
    void elCostoConsideraElTamanoDePaginaEnVariables() {
        String query = "query($n:Int!){ " + aliases(16, "(size:$n)", "totalElements") + " }";
        graphQl.document(query).variable("n", 100).execute()
                .errors().satisfy(errores -> assertThat(errores.get(0).getExtensions()).as(errores.toString())
                        .containsEntry("code", "QUERY_COST_LIMIT_EXCEEDED"));
        verifyNoInteractions(consultas, necesidades);
        devuelveUnaDonacion();
        graphQl.document(query).variable("n", 20).execute().errors().verify();
        verify(consultas, times(16)).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void unaOperacionCostosaNoEjecutadaNoBloqueaLaSeleccionada() {
        devuelveUnaDonacion();
        graphQl.document("query normal { donaciones { totalElements } } query costosa { "
                        + aliases(26, "", "totalElements") + " }")
                .operationName("normal").execute().errors().verify();
        verify(consultas).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void lasDirectivasNoCobranConsultasQueNoSeEjecutan() {
        devuelveUnaDonacion();
        graphQl.document("query($omitir:Boolean!){ donaciones { totalElements } "
                        + aliases(30, " @skip(if:$omitir)", "totalElements") + " }")
                .variable("omitir", true).execute().errors().verify();
        verify(consultas).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void conservaIntrospeccionYTypenameParaGraphiql() {
        devuelveUnaDonacion();
        graphQl.document("{ __schema { queryType { name } types { name kind } } "
                        + "donaciones { __typename content { __typename id } } }")
                .execute().errors().verify();
    }

    @Test
    void conservaFragmentosDentroDelPresupuesto() {
        devuelveUnaDonacion();
        graphQl.document("{ " + aliases(2, "", "...campos")
                        + " } fragment campos on PaginaDonaciones { totalElements }")
                .execute().errors().verify();
        verify(consultas, times(2)).donaciones("", null, null, null, null, null, 0, 20);
    }

    @Test
    void noCobraVariasVecesCamposQueGraphqlFusionaEnUnaConsulta() {
        devuelveUnaDonacion();
        graphQl.document("{ " + "donaciones { totalElements } ".repeat(30) + " }")
                .execute().errors().verify();
        verify(consultas).donaciones("", null, null, null, null, null, 0, 20);
    }
}
