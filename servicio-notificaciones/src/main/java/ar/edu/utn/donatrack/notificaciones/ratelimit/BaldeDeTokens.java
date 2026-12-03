package ar.edu.utn.donatrack.notificaciones.ratelimit;

/**
 * Algoritmo token bucket: el balde arranca lleno con {@code capacidad} fichas y se
 * recarga de forma continua a razón de {@code capacidad} fichas por {@code periodo}.
 * Cada solicitud consume una ficha; sin fichas, se rechaza e informa cuánto falta
 * para que vuelva a haber una. Permite ráfagas cortas hasta la capacidad y limita
 * el promedio sostenido.
 *
 * Para no acumular errores de redondeo se cuenta en enteros: una ficha equivale a
 * {@code periodo} unidades y por cada nanosegundo se recargan {@code capacidad} unidades.
 * Los tiempos se reciben de afuera (nanosegundos de un reloj monótono) para poder
 * probarlo sin esperar.
 */
final class BaldeDeTokens {

    private final long capacidad;
    private final long periodoNanos;
    private final long lleno;
    private long unidades;
    private long ultimaRecarga;

    BaldeDeTokens(long capacidad, long periodoNanos, long ahora) {
        if (capacidad <= 0 || periodoNanos <= 0) {
            throw new IllegalArgumentException("La capacidad y el período del límite tienen que ser positivos");
        }
        this.capacidad = capacidad;
        this.periodoNanos = periodoNanos;
        this.lleno = Math.multiplyExact(capacidad, periodoNanos);
        this.unidades = lleno;
        this.ultimaRecarga = ahora;
    }

    synchronized Consumo consumir(long ahora) {
        recargar(ahora);
        if (unidades >= periodoNanos) {
            unidades -= periodoNanos;
            return new Consumo(true, capacidad, unidades / periodoNanos, 0);
        }
        long faltan = periodoNanos - unidades;
        long espera = (faltan + capacidad - 1) / capacidad;
        return new Consumo(false, capacidad, 0, espera);
    }

    /** Un balde lleno es igual a uno nuevo: se puede descartar sin cambiar el comportamiento. */
    synchronized boolean estaLleno(long ahora) {
        recargar(ahora);
        return unidades >= lleno;
    }

    private void recargar(long ahora) {
        long transcurrido = ahora - ultimaRecarga;
        if (transcurrido > 0) {
            // Pasado un período el balde ya está lleno: acotar evita desbordes en esperas largas.
            long recarga = Math.min(transcurrido, periodoNanos) * capacidad;
            unidades = Math.min(lleno, unidades + recarga);
            ultimaRecarga = ahora;
        }
    }

    /**
     * Resultado de intentar consumir una ficha.
     *
     * @param permitido   si la solicitud puede seguir
     * @param limite      capacidad del balde (header X-RateLimit-Limit)
     * @param restantes   fichas enteras que quedan después de consumir (X-RateLimit-Remaining)
     * @param esperaNanos si se rechazó, cuánto falta para la próxima ficha
     */
    record Consumo(boolean permitido, long limite, long restantes, long esperaNanos) {

        /** Segundos enteros para el header Retry-After, redondeando para arriba y como mínimo 1. */
        long reintentarEnSegundos() {
            return Math.max(1, (esperaNanos + 999_999_999L) / 1_000_000_000L);
        }
    }
}
