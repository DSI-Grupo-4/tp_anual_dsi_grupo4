package ar.edu.utn.donatrack.notificaciones.ratelimit;

import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.assertj.core.api.Assertions.assertThat;

class LimitadorSolicitudesTest {
    @Test
    void limpiarConservaElCupoConsumidoYRetiraBaldesLlenos() {
        var reloj = new AtomicLong();
        var limitador = new LimitadorSolicitudes(reloj::get);
        assertThat(limitador.intentar("a", 1, Duration.ofSeconds(1)).permitido()).isTrue();
        limitador.limpiar(0);
        assertThat(limitador.baldesActivos()).isEqualTo(1);
        assertThat(limitador.intentar("a", 1, Duration.ofSeconds(1)).permitido()).isFalse();
        reloj.set(Duration.ofSeconds(1).toNanos());
        limitador.limpiar(reloj.get());
        assertThat(limitador.baldesActivos()).isZero();
        assertThat(limitador.intentar("a", 1, Duration.ofSeconds(1)).permitido()).isTrue();
        assertThat(limitador.intentar("a", 1, Duration.ofSeconds(1)).permitido()).isFalse();
    }

    @Test
    @Timeout(30)
    void limpiezaYConsumoConcurrentesNoDuplicanElCupo() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        try {
            for (int ronda = 0; ronda < 10_000; ronda++) {
                var reloj = new AtomicLong();
                var limitador = new LimitadorSolicitudes(reloj::get);
                limitador.intentar("usuario", 1, Duration.ofSeconds(1));
                // Hay exactamente una ficha disponible, sin recarga durante la carrera.
                reloj.set(Duration.ofSeconds(1).toNanos());
                var inicio = new CountDownLatch(1);
                Future<?> limpieza = pool.submit(() -> {
                    inicio.await();
                    for (int i = 0; i < 50; i++) limitador.limpiar(reloj.get());
                    return null;
                });
                Future<Integer> consumo = pool.submit(() -> {
                    inicio.await();
                    int aceptadas = 0;
                    for (int i = 0; i < 50; i++) {
                        if (limitador.intentar("usuario", 1, Duration.ofSeconds(1)).permitido()) aceptadas++;
                    }
                    return aceptadas;
                });
                inicio.countDown();
                limpieza.get(5, TimeUnit.SECONDS);
                assertThat(consumo.get(5, TimeUnit.SECONDS)).as("ronda %s", ronda).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Timeout(15)
    void solicitudesSimultaneasCompartenElMismoCupo() throws Exception {
        var limitador = new LimitadorSolicitudes(() -> 0);
        var pool = Executors.newFixedThreadPool(8);
        var inicio = new CountDownLatch(1);
        var tareas = new java.util.ArrayList<Future<Integer>>();
        try {
            for (int hilo = 0; hilo < 8; hilo++) tareas.add(pool.submit(() -> {
                inicio.await();
                int aceptadas = 0;
                for (int i = 0; i < 200; i++) {
                    if (limitador.intentar("compartido", 10, Duration.ofMinutes(1)).permitido()) aceptadas++;
                }
                return aceptadas;
            }));
            inicio.countDown();
            int total = 0;
            for (var tarea : tareas) total += tarea.get(5, TimeUnit.SECONDS);
            assertThat(total).isEqualTo(10);
        } finally { pool.shutdownNow(); }
    }
}
