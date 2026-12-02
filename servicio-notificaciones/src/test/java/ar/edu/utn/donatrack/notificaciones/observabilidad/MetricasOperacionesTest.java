package ar.edu.utn.donatrack.notificaciones.observabilidad;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class MetricasOperacionesTest {
    @Test void cuentaExitosYErroresSinCambiarResultadoNiExcepcion() throws Throwable {
        var registry = new SimpleMeterRegistry();
        var metricas = new MetricasOperaciones(registry);
        var point = mock(ProceedingJoinPoint.class);
        Object respuesta = new Object();
        when(point.proceed()).thenReturn(respuesta);
        assertThat(metricas.operacion0(point)).isSameAs(respuesta);
        RuntimeException error = new IllegalStateException("fallo de prueba");
        when(point.proceed()).thenThrow(error);
        assertThatThrownBy(() -> metricas.operacion0(point)).isSameAs(error);
        assertThat(registry.find("donatrack.operacion").tag("resultado", "exito").timers().stream().mapToLong(t -> t.count()).sum()).isEqualTo(1);
        assertThat(registry.find("donatrack.operacion").tag("resultado", "error").timers().stream().mapToLong(t -> t.count()).sum()).isEqualTo(1);
    }
}
