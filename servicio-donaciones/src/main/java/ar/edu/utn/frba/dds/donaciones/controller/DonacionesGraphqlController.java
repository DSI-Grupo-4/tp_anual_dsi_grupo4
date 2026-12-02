package ar.edu.utn.frba.dds.donaciones.controller;

import ar.edu.utn.frba.dds.donaciones.domain.categorias.Categoria;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.Subcategoria;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EstadoTrack;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.EntidadBeneficiariaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.NecesidadDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PaginaDTO;
import ar.edu.utn.frba.dds.donaciones.seguridad.UsuarioToken;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import ar.edu.utn.frba.dds.donaciones.service.NecesidadService;
import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.schema.DataFetchingEnvironment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.GraphQlExceptionHandler;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.execution.ErrorType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;

/**
 * Entrega 7: GraphQL de servicio-donaciones (esquema en resources/graphql/donaciones.graphqls).
 * No tiene lógica de negocio propia: delega en ConsultaAdministracionService (Specification y
 * paginación, las mismas de /api/administracion) y en NecesidadService. La selección de campos
 * la resuelve GraphQL sobre los DTO que devuelven esos servicios.
 *
 * Autorización: POST /graphql es un solo endpoint, así que SeguridadApiConfig deja pasar a ADMIN
 * y DONANTE y cada consulta exige su rol acá, con el mismo criterio de UsuarioToken.exigirDonante:
 * si hay token (seguridad habilitada) se controla el rol; sin token (seguridad deshabilitada) la
 * API está abierta como el resto, salvo misDonaciones, que sin token no sabe de quién es.
 */
@Controller
public class DonacionesGraphqlController {

    private final ConsultaAdministracionService consultas;
    private final NecesidadService necesidadService;

    public DonacionesGraphqlController(ConsultaAdministracionService consultas, NecesidadService necesidadService) {
        this.consultas = consultas;
        this.necesidadService = necesidadService;
    }

    @QueryMapping
    public PaginaDTO<DonacionDTO> donaciones(@Argument EstadoTrack estado, @Argument Categoria categoria,
                                             @Argument Subcategoria subcategoria,
                                             @Argument int page, @Argument int size) {
        exigirAdmin();
        return consultas.donaciones("", estado, categoria, subcategoria, null, null, page, size);
    }

    /** El donante sale solo del token (claim donante_id): el esquema no recibe ningún id. */
    @QueryMapping
    public PaginaDTO<DonacionDTO> misDonaciones(@Argument EstadoTrack estado, @Argument Categoria categoria,
                                                @Argument Subcategoria subcategoria,
                                                @Argument int page, @Argument int size) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Long donanteId = UsuarioToken.tieneRol(auth, UsuarioToken.DONANTE)
                ? UsuarioToken.donanteId(auth).orElse(null) : null;
        if (donanteId == null) {
            throw new AccessDeniedException("Solo un donante autenticado puede consultar sus donaciones");
        }
        return consultas.donaciones("", estado, categoria, subcategoria, donanteId, null, page, size);
    }

    @QueryMapping
    public PaginaDTO<EntidadBeneficiariaDTO> entidadesBeneficiarias(@Argument String q, @Argument Boolean activa,
                                                                    @Argument int page, @Argument int size) {
        exigirAdmin();
        return consultas.entidades(q == null ? "" : q, activa, page, size);
    }

    /**
     * Necesidades de todas las entidades de la página con una sola consulta (no una por entidad),
     * y solo si el cliente pide el campo "necesidades".
     */
    @BatchMapping(typeName = "EntidadBeneficiaria", field = "necesidades")
    public Map<EntidadBeneficiariaDTO, List<NecesidadDTO>> necesidades(List<EntidadBeneficiariaDTO> entidades) {
        Map<Long, List<NecesidadDTO>> porEntidad =
                necesidadService.obtenerPorEntidades(entidades.stream().map(EntidadBeneficiariaDTO::getId).toList());
        Map<EntidadBeneficiariaDTO, List<NecesidadDTO>> resultado = new HashMap<>();
        entidades.forEach(e -> resultado.put(e, porEntidad.getOrDefault(e.getId(), List.of())));
        return resultado;
    }

    /** Con token se exige ADMIN; sin token (seguridad deshabilitada) no se restringe, como en el resto de la API. */
    private static void exigirAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken && !UsuarioToken.tieneRol(auth, UsuarioToken.ADMIN)) {
            throw new AccessDeniedException("Esta consulta es solo para administradores");
        }
    }

    /** Página o tamaño inválidos: igual que el 400 del REST, y no un INTERNAL_ERROR sin mensaje. */
    @GraphQlExceptionHandler
    public GraphQLError paginaInvalida(IllegalArgumentException ex, DataFetchingEnvironment env) {
        return GraphqlErrorBuilder.newError(env).errorType(ErrorType.BAD_REQUEST).message(ex.getMessage()).build();
    }

    @GraphQlExceptionHandler
    public GraphQLError accesoDenegado(AccessDeniedException ex, DataFetchingEnvironment env) {
        return GraphqlErrorBuilder.newError(env).errorType(ErrorType.FORBIDDEN).message(ex.getMessage()).build();
    }
}
