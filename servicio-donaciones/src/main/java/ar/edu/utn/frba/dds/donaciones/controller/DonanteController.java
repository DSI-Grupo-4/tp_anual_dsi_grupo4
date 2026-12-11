package ar.edu.utn.frba.dds.donaciones.controller;

import ar.edu.utn.frba.dds.donaciones.dto.DonanteDTO;
import ar.edu.utn.frba.dds.donaciones.dto.ImportacionDonantesDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PersonaHumanaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.PersonaJuridicaDTO;
import ar.edu.utn.frba.dds.donaciones.service.DonanteService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Tag(name = "Donantes", description = "Alta, edición e importación masiva por CSV de personas donantes (humanas o jurídicas)")
@RestController
@RequestMapping("/api/donantes")
public class DonanteController {

    private final DonanteService donanteService;

    public DonanteController(DonanteService donanteService) {
        this.donanteService = donanteService;
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Listar donantes", description = "Devuelve todas las personas donantes registradas, humanas y jurídicas.")
    @GetMapping
    public List<DonanteDTO> obtenerTodos() {
        return donanteService.obtenerTodos();
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Obtener un donante", description = "Devuelve los datos de una persona donante. 404 si no existe.")
    @GetMapping("/{id}")
    public DonanteDTO obtenerPorId(@io.swagger.v3.oas.annotations.Parameter(description = "ID del donante", example = "1") @PathVariable Long id) {
        return donanteService.buscarPorId(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Dar de alta un donante humano", description = "Registra una persona humana donante con sus datos personales, su dirección y sus medios de contacto (el email es obligatorio).")
    @PostMapping("/humanos")
    @ResponseStatus(HttpStatus.CREATED)
    public DonanteDTO crearHumano(@Valid @RequestBody PersonaHumanaDTO dto) {
        return donanteService.crearDonanteHumano(dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Dar de alta un donante jurídico", description = "Registra una persona jurídica donante: razón social, tipo, rubro y medios de contacto.")
    @PostMapping("/juridicos")
    @ResponseStatus(HttpStatus.CREATED)
    public DonanteDTO crearJuridico(@Valid @RequestBody PersonaJuridicaDTO dto) {
        return donanteService.crearDonanteJuridico(dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Actualizar un donante", description = "Reemplaza los datos de una persona donante.")
    @PutMapping("/{id}")
    public DonanteDTO actualizar(@io.swagger.v3.oas.annotations.Parameter(description = "ID del donante", example = "1") @PathVariable Long id, @Valid @RequestBody DonanteDTO dto) {
        // PUT reemplaza el estado completo: el cliente debe mandar todos los
        // campos que quiere conservar (semántica estándar de PUT). El tipo
        // (humano/jurídico) NO lo decide el body — es inmutable y se
        // determina en DonanteService a partir del donante real ya guardado;
        // antes se confiaba en dto.getTipo() y un mismatch tiraba
        // ClassCastException (500 sin manejar, ver scan de calidad).
        return donanteService.actualizar(id, dto);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Registrar interacción", description = "Invocar al iniciar sesión o realizar una interacción del usuario. Reinicia el plazo de inactividad; no enviar automáticamente por tareas del servidor.")
    @PostMapping("/{id}/interacciones")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registrarInteraccion(@PathVariable Long id) {
        donanteService.registrarInteraccion(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Dar de baja un donante", description = "Baja lógica: el donante no se borra físicamente, conserva todas sus solicitudes y donaciones históricas. Queda inactivo (no puede registrar nuevas solicitudes/donaciones ni modificar sus datos); los procesos de donaciones ya en curso no se ven afectados.")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@io.swagger.v3.oas.annotations.Parameter(description = "ID del donante", example = "1") @PathVariable Long id) {
        donanteService.eliminar(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Reactivar un donante", description = "Única operación de modificación permitida sobre un donante inactivo (dado de baja lógica con DELETE).")
    @PatchMapping("/{id}/reactivar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reactivar(@io.swagger.v3.oas.annotations.Parameter(description = "ID del donante", example = "1") @PathVariable Long id) {
        donanteService.reactivar(id);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Importar donantes desde un CSV", description = "Seleccionar el archivo CSV de ejemplo en src/data. Devuelve solo la cantidad importada, no el detalle de cada donante (evita la latencia de serializar miles de registros) -- para consultarlos, usar GET /api/donantes.")
    @PostMapping(value = "/importar", consumes = "multipart/form-data")
    public ImportacionDonantesDTO importar(
            @io.swagger.v3.oas.annotations.Parameter(description = "Seleccionar CSV UTF-8; ejemplo incluido en servicio-donaciones/src/data.") @RequestParam MultipartFile archivo) {

        return donanteService.importarCSV(archivo);
    }
}
