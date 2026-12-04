package ar.edu.utn.frba.dds.donaciones.observabilidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class ContextoTrazaTest {

    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Test
    void sinTrazasNoCapturaNadaYEjecutaLaTarea() throws Exception {
        AtomicBoolean corrio = new AtomicBoolean();
        assertThat(ContextoTraza.NINGUNO.capturar()).isNull();
        ContextoTraza.NINGUNO.dentroDe(TRACEPARENT, "x", () -> corrio.set(true));
        assertThat(corrio).isTrue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void capturaElTraceparentDeLaTrazaEnCurso() {
        Tracer tracer = mock(Tracer.class);
        Propagator propagator = mock(Propagator.class);
        Span span = mock(Span.class);
        TraceContext contexto = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(contexto);
        doAnswer(invocacion -> {
            Map<String, String> portador = invocacion.getArgument(1);
            Propagator.Setter<Map<String, String>> setter = invocacion.getArgument(2);
            setter.set(portador, "traceparent", TRACEPARENT);
            return null;
        }).when(propagator).inject(any(), any(), any());

        assertThat(new ContextoTraza(tracer, propagator).capturar()).isEqualTo(TRACEPARENT);
    }

    @Test
    void sinSpanEnCursoNoHayTraceparent() {
        Tracer tracer = mock(Tracer.class);
        assertThat(new ContextoTraza(tracer, mock(Propagator.class)).capturar()).isNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void retomaLaTrazaGuardadaYCierraElSpan() throws Exception {
        Tracer tracer = mock(Tracer.class);
        Propagator propagator = mock(Propagator.class);
        Span.Builder constructor = mock(Span.Builder.class);
        Span span = mock(Span.class);
        Tracer.SpanInScope alcance = mock(Tracer.SpanInScope.class);
        when(propagator.extract(any(Map.class), any(Propagator.Getter.class))).thenReturn(constructor);
        when(constructor.name("reenvio")).thenReturn(constructor);
        when(constructor.start()).thenReturn(span);
        when(tracer.withSpan(span)).thenReturn(alcance);
        AtomicBoolean corrio = new AtomicBoolean();

        new ContextoTraza(tracer, propagator).dentroDe(TRACEPARENT, "reenvio", () -> corrio.set(true));

        assertThat(corrio).isTrue();
        verify(span).end();
    }

    @Test
    @SuppressWarnings("unchecked")
    void siLaTareaFallaMarcaElErrorEnElSpanYRelanza() {
        Tracer tracer = mock(Tracer.class);
        Propagator propagator = mock(Propagator.class);
        Span.Builder constructor = mock(Span.Builder.class);
        Span span = mock(Span.class);
        when(propagator.extract(any(Map.class), any(Propagator.Getter.class))).thenReturn(constructor);
        when(constructor.name("reenvio")).thenReturn(constructor);
        when(constructor.start()).thenReturn(span);
        when(tracer.withSpan(span)).thenReturn(mock(Tracer.SpanInScope.class));
        IllegalStateException falla = new IllegalStateException("Rabbit caido");

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                new ContextoTraza(tracer, propagator).dentroDe(TRACEPARENT, "reenvio", () -> { throw falla; }))
                .isSameAs(falla);
        verify(span).error(falla);
        verify(span).end();
    }
}
