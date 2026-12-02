package ar.edu.utn.frba.dds.donaciones.observabilidad;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.io.UncheckedIOException;

/** Cuenta archivos de las bandejas reales, sin leer datos personales ni modificar reintentos. */
@Component
public class MetricasPendientes {
    public MetricasPendientes(MeterRegistry registry,
            @Value("${notificaciones.pendientes-dir:.datos/donaciones/notificaciones-pendientes}") String notificaciones,
            @Value("${incentivos.pendientes-dir:.datos/donaciones/incentivos-pendientes}") String incentivos,
            @Value("${cuentas.pendientes-dir:.datos/donaciones/cuentas-pendientes}") String cuentas) {
        registrar(registry, "notificaciones", notificaciones);
        registrar(registry, "incentivos", incentivos);
        registrar(registry, "cuentas", cuentas);
    }
    private void registrar(MeterRegistry registry, String destino, String directorio) {
        Gauge.builder("donatrack.integracion.pendientes", Path.of(directorio), MetricasPendientes::contar)
            .description("Archivos JSON pendientes; NaN indica error de lectura")
            .tag("destino", destino).strongReference(true).register(registry);
    }
    static double contar(Path directorio) {
        if (Files.notExists(directorio)) return 0;
        try (var archivos = Files.list(directorio)) {
            return archivos.filter(p -> p.getFileName().toString().endsWith(".json")).count();
        } catch (IOException | UncheckedIOException | SecurityException error) { return Double.NaN; }
    }
}
