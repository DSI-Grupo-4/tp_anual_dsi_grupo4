package ar.edu.utn.frba.dds.donaciones.controller;
import ar.edu.utn.frba.dds.donaciones.dto.*;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EstadoTrack;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.*;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import io.swagger.v3.oas.annotations.tags.Tag;
/** Lecturas administrativas paginadas. Integración de permisos ADMIN a cargo de Persona 2. */
@Tag(name = "Administración", description = "Consultas paginadas y con filtros para el panel de administración")
@RestController
@RequestMapping("/api/administracion")
public class AdministracionController {
    private final ConsultaAdministracionService consultas;
    public AdministracionController(ConsultaAdministracionService consultas) { this.consultas=consultas; }
    @io.swagger.v3.oas.annotations.Operation(summary = "Obtener el resumen del panel", description = "Cantidad de donantes activos, entidades activas, donaciones en depósito y donaciones asignadas.")
    @GetMapping("/resumen") public Map<String,Long> resumen() { return consultas.resumen(); }
    @io.swagger.v3.oas.annotations.Operation(summary = "Buscar donantes", description = "Listado paginado de donantes, con búsqueda por texto y filtro por activo o inactivo.")
    @GetMapping("/donantes") public PaginaDTO<DonanteDTO> donantes(@RequestParam(defaultValue="") String q,
        @RequestParam(required=false) Boolean activo, @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        return consultas.donantes(q,activo,page,size);
    }
    @io.swagger.v3.oas.annotations.Operation(summary = "Buscar entidades beneficiarias", description = "Listado paginado de entidades beneficiarias, con búsqueda por texto y filtro por activa o inactiva.")
    @GetMapping("/entidades") public PaginaDTO<EntidadBeneficiariaDTO> entidades(@RequestParam(defaultValue="") String q,
        @RequestParam(required=false) Boolean activa, @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        return consultas.entidades(q,activa,page,size);
    }
    @io.swagger.v3.oas.annotations.Operation(summary = "Buscar donaciones", description = "Listado paginado de donaciones, con búsqueda por texto y filtros por estado, categoría, subcategoría, donante, entidad y rango de fechas.")
    @GetMapping("/donaciones") public PaginaDTO<DonacionDTO> donaciones(@RequestParam(defaultValue="") String q,
        @RequestParam(required=false) EstadoTrack estado, @RequestParam(required=false) Categoria categoria,
        @RequestParam(required=false) Subcategoria subcategoria, @RequestParam(required=false) Long donanteId,
        @RequestParam(required=false) Long entidadId,
        @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate desde,
        @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate hasta,
        @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
        return consultas.donaciones(q,estado,categoria,subcategoria,donanteId,entidadId,desde,hasta,page,size);
    }
}
