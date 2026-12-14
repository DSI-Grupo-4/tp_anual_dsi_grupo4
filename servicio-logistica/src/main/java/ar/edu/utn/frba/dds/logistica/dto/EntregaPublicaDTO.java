package ar.edu.utn.frba.dds.logistica.dto;

import ar.edu.utn.frba.dds.logistica.domain.rutas.Direccion;
import ar.edu.utn.frba.dds.logistica.domain.rutas.Entrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.FotoEntrega;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Entrega realizada, con fotos opcionales, para la galería y el mapa públicos. Sin dirección de texto
 * ni camión: solo las coordenadas (si la sede de la entidad las tiene) y las fotos.
 */
@Schema(example = """
{
  "idEntrega": 1,
  "idDonacionAsociada": 15,
  "idEntidadBeneficiariaAsociada": 3,
  "fechaHoraEntrega": "2026-11-03T17:30:00",
  "latitud": -34.348,
  "longitud": -58.795,
  "fotos": [{"url": "/api/fotos/671f...", "fecha": "2026-11-03"}]
}
""")
public record EntregaPublicaDTO(
        Integer idEntrega,
        Integer idDonacionAsociada,
        Integer idEntidadBeneficiariaAsociada,
        LocalDateTime fechaHoraEntrega,
        Double latitud,
        Double longitud,
        List<FotoVista> fotos) {

    public record FotoVista(String url, LocalDate fecha) {
    }

    public static EntregaPublicaDTO desde(Entrega entrega) {
        Direccion direccion = entrega.getDireccionDestino();
        boolean conCoordenadas = direccion != null && direccion.tieneCoordenadas();
        Double latitud = conCoordenadas ? direccion.getLatitud() : null;
        Double longitud = conCoordenadas ? direccion.getLongitud() : null;
        return new EntregaPublicaDTO(
                entrega.getIdEntrega(),
                entrega.getIdDonacionAsociada(),
                entrega.getIdEntidadBeneficiariaAsociada(),
                entrega.getFechaHoraEntrega(),
                latitud,
                longitud,
                (entrega.getFotos() == null ? List.<FotoEntrega>of() : entrega.getFotos()).stream()
                        .filter(f -> esUrlSegura(f.getUrl()))
                        .map(f -> new FotoVista(f.getUrl(), f.getFecha()))
                        .toList());
    }

    /** Solo http(s): nunca se expone una URL con otro esquema (javascript:, data:, file:). */
    private static boolean esUrlSegura(String url) {
        if (url == null) {
            return false;
        }
        String minusculas = url.trim().toLowerCase();
        return minusculas.startsWith("https://") || minusculas.startsWith("http://");
    }
}
