package ar.edu.utn.frba.dds.logistica.controller;

import ar.edu.utn.frba.dds.logistica.dto.EntregaPublicaDTO;
import ar.edu.utn.frba.dds.logistica.service.ConsultaEntregasPublicas;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Para la galería y el mapa públicos del cliente web. Sin dirección de texto ni camión. */
@RestController
@RequestMapping("/api/publico/entregas")
public class EntregasPublicasController {

    private final ConsultaEntregasPublicas consultas;

    public EntregasPublicasController(ConsultaEntregasPublicas consultas) {
        this.consultas = consultas;
    }

    @Operation(summary = "Entregas realizadas con ubicación", description = "Para el mapa público, sin exigir foto ni limitar a las últimas 100 entregas.")
    @GetMapping("/mapa")
    public List<EntregaPublicaDTO> paraMapa() {
        return consultas.paraMapa();
    }

    @Operation(summary = "Entregas realizadas y con foto", description = "Las más recientes primero, hasta el límite pedido.")
    @GetMapping
    public List<EntregaPublicaDTO> conFoto(@RequestParam(defaultValue = "100") int limite) {
        return consultas.conFoto(limite);
    }
}
