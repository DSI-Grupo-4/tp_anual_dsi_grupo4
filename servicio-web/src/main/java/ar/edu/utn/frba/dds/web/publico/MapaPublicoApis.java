package ar.edu.utn.frba.dds.web.publico;

import ar.edu.utn.frba.dds.web.client.donaciones.DonacionApi;
import ar.edu.utn.frba.dds.web.client.donaciones.DonacionesClient;
import ar.edu.utn.frba.dds.web.client.donaciones.EntidadApi;
import ar.edu.utn.frba.dds.web.client.logistica.EntregaPublicaApi;
import ar.edu.utn.frba.dds.web.client.logistica.LogisticaClient;
import ar.edu.utn.frba.dds.web.config.CredencialesKeycloak;
import ar.edu.utn.frba.dds.web.error.BackendException;
import ar.edu.utn.frba.dds.web.mapa.Marcador;
import ar.edu.utn.frba.dds.web.mapa.MarcadoresMapa;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Entregas realizadas con la sede de la entidad ubicada en el mapa. Sale de
 * GET /api/publico/entregas/mapa (Logística), con el nombre de la entidad y la descripción
 * de la donación de GET /api/entidades y /api/donaciones (Donaciones).
 */
@Service
public class MapaPublicoApis implements MapaPublico {

    private static final Logger log = LoggerFactory.getLogger(MapaPublicoApis.class);

    private final LogisticaClient logistica;
    private final DonacionesClient donaciones;

    public MapaPublicoApis(LogisticaClient logistica, DonacionesClient donaciones) {
        this.logistica = logistica;
        this.donaciones = donaciones;
    }

    @Override
    public MarcadoresMapa entregasRealizadas() {
        List<EntregaPublicaApi> entregas;
        try {
            entregas = CredencialesKeycloak.comoServicio(logistica::entregasParaMapa);
            if (entregas == null) {
                return new MarcadoresMapa(List.of(), MarcadoresMapa.Origen.NO_DISPONIBLE);
            }
        } catch (BackendException e) {
            log.warn("Mapa público no disponible: {}", e.getMessage());
            return new MarcadoresMapa(List.of(), MarcadoresMapa.Origen.NO_DISPONIBLE);
        }
        List<EntregaPublicaApi> conCoordenadas = entregas.stream().filter(EntregaPublicaApi::tieneCoordenadas).toList();
        if (conCoordenadas.isEmpty()) {
            return new MarcadoresMapa(List.of(), MarcadoresMapa.Origen.SIN_COORDENADAS);
        }
        Map<Long, EntidadApi> entidades = porId(intentar(donaciones::entidades), EntidadApi::id);
        Map<Long, DonacionApi> donacionesPorId = porId(intentar(donaciones::donaciones), DonacionApi::id);
        List<Marcador> marcadores = conCoordenadas.stream()
                .map(e -> marcador(e, entidades, donacionesPorId))
                .toList();
        return new MarcadoresMapa(marcadores, MarcadoresMapa.Origen.REAL);
    }

    private static Marcador marcador(EntregaPublicaApi entrega, Map<Long, EntidadApi> entidades, Map<Long, DonacionApi> donaciones) {
        EntidadApi entidad = entrega.idEntidadBeneficiariaAsociada() == null ? null
                : entidades.get(entrega.idEntidadBeneficiariaAsociada().longValue());
        DonacionApi donacion = entrega.idDonacionAsociada() == null ? null
                : donaciones.get(entrega.idDonacionAsociada().longValue());
        String titulo = entidad != null ? entidad.nombre() : "Entrega realizada";
        String detalle = donacion != null && donacion.descripcionItem() != null ? donacion.descripcionItem() : "Donación entregada";
        return Marcador.de(entrega.latitud(), entrega.longitud(), titulo, detalle, entrega.fechaHoraEntrega(), Marcador.ENTREGA);
    }

    private static <T> Map<Long, T> porId(List<T> lista, Function<T, Long> id) {
        return lista.stream().filter(x -> id.apply(x) != null).collect(Collectors.toMap(id, Function.identity(), (a, b) -> a));
    }

    /** Si Donaciones no responde, conserva los marcadores con títulos y detalles genéricos. */
    private static <T> List<T> intentar(java.util.function.Supplier<List<T>> llamada) {
        try {
            List<T> resultado = CredencialesKeycloak.comoServicio(llamada);
            return resultado == null ? List.of() : resultado;
        } catch (BackendException e) {
            log.warn("Mapa público sin datos: {}", e.getMessage());
            return List.of();
        }
    }
}
