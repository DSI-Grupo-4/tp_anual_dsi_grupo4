package ar.edu.utn.frba.dds.incentivos.observabilidad;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class MetricasOperaciones {
    private final MeterRegistry registry;
    public MetricasOperaciones(MeterRegistry registry) {
        this.registry = registry;
        for (String operacion : new String[]{"verificar_misiones", "cerrar_ranking"}) {
            timer(operacion, "exito");
            timer(operacion, "error");
        }
    }
    private Timer timer(String operacion, String resultado) {
        return Timer.builder("donatrack.operacion").description("Invocaciones y duracion de operaciones de negocio")
            .tags("operacion", operacion, "resultado", resultado).register(registry);
    }
    private Object medir(ProceedingJoinPoint point, String operacion) throws Throwable {
        Timer.Sample sample = Timer.start(registry);
        String resultado = "error";
        try { Object respuesta = point.proceed(); resultado = "exito"; return respuesta; }
        finally { sample.stop(timer(operacion, resultado)); }
    }
    @Around("execution(* ar.edu.utn.frba.dds.incentivos.scheduler.IncentivosScheduler.ejecutarVerificacionVigenciaMisiones(..))")
    public Object operacion0(ProceedingJoinPoint point) throws Throwable { return medir(point, "verificar_misiones"); }
    @Around("execution(* ar.edu.utn.frba.dds.incentivos.scheduler.IncentivosScheduler.ejecutarCierreMensualRanking(..))")
    public Object operacion1(ProceedingJoinPoint point) throws Throwable { return medir(point, "cerrar_ranking"); }
}
