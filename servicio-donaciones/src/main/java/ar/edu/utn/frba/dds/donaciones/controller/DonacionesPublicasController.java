package ar.edu.utn.frba.dds.donaciones.controller;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionDestacadaDTO;
import ar.edu.utn.frba.dds.donaciones.service.ConsultaAdministracionService;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.tags.Tag;
@Tag(name = "Datos públicos", description = "Información pública de la plataforma, accesible sin autenticación")
@RestController
@RequestMapping("/api/publico/donaciones")
public class DonacionesPublicasController {
    private final ConsultaAdministracionService consultas;
    public DonacionesPublicasController(ConsultaAdministracionService consultas) { this.consultas=consultas; }
    @io.swagger.v3.oas.annotations.Operation(summary = "Listar donaciones destacadas", description = "Donaciones entregadas en los últimos 30 días, de la más reciente a la más antigua, sin datos que identifiquen a quien donó. El parámetro limite va de 1 a 20.")
    @GetMapping("/destacadas")
    public List<DonacionDestacadaDTO> destacadas(@RequestParam(defaultValue="6") int limite) { return consultas.destacadas(limite); }
}
