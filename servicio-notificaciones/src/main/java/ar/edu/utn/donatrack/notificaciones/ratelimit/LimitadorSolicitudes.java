package ar.edu.utn.donatrack.notificaciones.ratelimit;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

/**
 * Un balde de fichas por clave (categoría + solicitante), guardado en memoria.
 *
 * Alcance: el cupo es por instancia del servicio. Con dos instancias detrás de un
 * balanceador, cada usuario tendría en total el doble del límite. Para un límite
 * global habría que guardar los baldes en un almacenamiento compartido (por
 * ejemplo Redis); ver observabilidad/RATE-LIMITING.md.
 *
 * Para que el mapa no crezca sin fin, cada {@value #LIMPIAR_CADA} solicitudes se
 * descartan los baldes llenos (equivalen a uno nuevo).
 */
final class LimitadorSolicitudes {

    static final int LIMPIAR_CADA = 1_000;

    private final Map<String, BaldeDeTokens> baldes = new ConcurrentHashMap<>();
    private final AtomicLong solicitudes = new AtomicLong();
    private final LongSupplier reloj;

    LimitadorSolicitudes(LongSupplier reloj) {
        this.reloj = reloj;
    }

    LimitadorSolicitudes() {
        this(System::nanoTime);
    }

    BaldeDeTokens.Consumo intentar(String clave, int capacidad, Duration periodo) {
        long ahora = reloj.getAsLong();
        if (solicitudes.incrementAndGet() % LIMPIAR_CADA == 0) {
            limpiar(ahora);
        }
        var resultado = new AtomicReference<BaldeDeTokens.Consumo>();
        // Crear y consumir bajo el mismo bloqueo por clave que usa la limpieza.
        baldes.compute(clave, (k, existente) -> {
            long instante = reloj.getAsLong();
            BaldeDeTokens balde = existente == null
                    ? new BaldeDeTokens(capacidad, periodo.toNanos(), instante) : existente;
            resultado.set(balde.consumir(instante));
            return balde;
        });
        return resultado.get();
    }

    int baldesActivos() {
        return baldes.size();
    }

    void limpiar(long ahora) {
        // La comprobacion y la eliminacion deben ser atomicas respecto del consumo.
        for (String clave : baldes.keySet()) {
            baldes.computeIfPresent(clave, (k, balde) -> balde.estaLleno(ahora) ? null : balde);
        }
    }
}
