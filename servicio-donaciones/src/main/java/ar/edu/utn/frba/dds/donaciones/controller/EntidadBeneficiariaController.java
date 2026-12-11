package ar.edu.utn.frba.dds.donaciones.controller;

import ar.edu.utn.frba.dds.donaciones.dto.EntidadBeneficiariaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PersonaHumanaDTO;
import ar.edu.utn.frba.dds.donaciones.service.EntidadBeneficiariaService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "Entidades beneficiarias", description = "Gestión de entidades beneficiarias registradas")
@RestController
@RequestMapping("/api/entidades")
public class EntidadBeneficiariaController {

    private final EntidadBeneficiariaService entidadService;

    public EntidadBeneficiariaController(EntidadBeneficiariaService entidadService) {
        this.entidadService = entidadService;
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Listar entidades beneficiarias", description = "Devuelve todas las entidades beneficiarias registradas.")
    @GetMapping
    public List<EntidadBeneficiariaDTO> obtenerTodas() {
        return entidadService.obtenerTodas();
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Obtener una entidad beneficiaria", description = "Devuelve los datos de una entidad beneficiaria. 404 si no existe.")
    @GetMapping("/{id}")
    public EntidadBeneficiariaDTO obtenerPorId(@io.swagger.v3.oas.annotations.Parameter(description = "ID de la entidad beneficiaria", example = "1") @PathVariable Long id) {
        return entidadService.obtenerPorId(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Dar de alta una entidad beneficiaria", description = "Registra una entidad beneficiaria nueva.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EntidadBeneficiariaDTO crear(@Valid @RequestBody EntidadBeneficiariaDTO dto) {
        return entidadService.crear(dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Agregar un representante a una entidad",
            description = "Suma un representante con su propio correo, sin reemplazar a los actuales. "
                    + "Lo puede pedir un ADMIN o un representante de esta entidad. No otorga ADMIN.")
    @PostMapping("/{id}/representantes")
    public EntidadBeneficiariaDTO agregarRepresentante(
            @PathVariable Long id, @Valid @RequestBody PersonaHumanaDTO dto) {
        return entidadService.agregarRepresentante(id, dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Actualizar una entidad beneficiaria", description = "Reemplaza los datos de una entidad beneficiaria.")
    @PutMapping("/{id}")
    public EntidadBeneficiariaDTO actualizar(
            @io.swagger.v3.oas.annotations.Parameter(description = "ID de la entidad beneficiaria", example = "1") @PathVariable Long id,
            @Valid @RequestBody EntidadBeneficiariaDTO dto) {
        return entidadService.actualizar(id, dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Dar de baja una entidad beneficiaria", description = "Baja lógica: la entidad no se borra físicamente. Se eliminan solo las necesidades sin donación asociada ni cantidad recibida; las vinculadas a donaciones se conservan y dejan de estar disponibles para nuevas asignaciones. Las entregas ya en curso siguen su circuito normal.")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@io.swagger.v3.oas.annotations.Parameter(description = "ID de la entidad beneficiaria", example = "1") @PathVariable Long id) {
        entidadService.eliminar(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Reactivar una entidad beneficiaria", description = "Única operación de modificación permitida sobre una entidad inactiva (dada de baja lógica con DELETE).")
    @PatchMapping("/{id}/reactivar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reactivar(@io.swagger.v3.oas.annotations.Parameter(description = "ID de la entidad beneficiaria", example = "1") @PathVariable Long id) {
        entidadService.reactivar(id);
    }
}
