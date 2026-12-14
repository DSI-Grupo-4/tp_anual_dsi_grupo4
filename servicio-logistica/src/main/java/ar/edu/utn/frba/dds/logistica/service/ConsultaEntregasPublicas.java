package ar.edu.utn.frba.dds.logistica.service;

import ar.edu.utn.frba.dds.logistica.domain.rutas.Entrega;
import ar.edu.utn.frba.dds.logistica.domain.rutas.EstadoEntrega;
import ar.edu.utn.frba.dds.logistica.dto.EntregaPublicaDTO;
import ar.edu.utn.frba.dds.logistica.repository.EntregaRepository;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;

/** Entregas realizadas para la galería y el mapa públicos (sin dirección de texto ni camión). */
@Service
public class ConsultaEntregasPublicas {

    private final EntregaRepository entregas;

    public ConsultaEntregasPublicas(EntregaRepository entregas) {
        this.entregas = entregas;
    }

    public List<EntregaPublicaDTO> conFoto(int limite) {
        if (limite < 1 || limite > 100) {
            throw new IllegalArgumentException("El límite debe estar entre 1 y 100");
        }
        return entregas.findByEstadoEntregaInOrderByIdEntrega(List.of(EstadoEntrega.ENTREGADA)).stream()
                .filter(ConsultaEntregasPublicas::tieneFotoSegura)
                .sorted(Comparator.comparing(Entrega::getFechaHoraEntrega).reversed())
                .limit(limite)
                .map(EntregaPublicaDTO::desde)
                .toList();
    }

    /** Todas las entregas ubicables, tengan o no foto; la galería conserva su límite. */
    public List<EntregaPublicaDTO> paraMapa() {
        return entregas.findByEstadoEntregaInOrderByIdEntrega(List.of(EstadoEntrega.ENTREGADA)).stream()
                .filter(e -> e.getDireccionDestino() != null && e.getDireccionDestino().tieneCoordenadas())
                .map(EntregaPublicaDTO::desde)
                .toList();
    }

    private static boolean tieneFotoSegura(Entrega entrega) {
        return entrega.getFotos() != null && entrega.getFotos().stream().anyMatch(f -> esUrlSegura(f.getUrl()));
    }

    /** Solo http(s): descarta fotos con un esquema distinto que hayan quedado de datos de prueba viejos. */
    private static boolean esUrlSegura(String url) {
        if (url == null) {
            return false;
        }
        String minusculas = url.trim().toLowerCase();
        return minusculas.startsWith("https://") || minusculas.startsWith("http://");
    }
}
