package ar.edu.utn.frba.dds.donaciones.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "Estado del servicio", description = "Verificación de que el servicio está activo")
@RestController
public class ServicioDonacionesController {

    @io.swagger.v3.oas.annotations.Operation(summary = "Verificar que el servicio está activo", description = "Devuelve un texto fijo si el servicio está levantado.")
    @GetMapping("/ping")
    public String ping() {
        return "Servicio Donaciones OK";
    }
}
