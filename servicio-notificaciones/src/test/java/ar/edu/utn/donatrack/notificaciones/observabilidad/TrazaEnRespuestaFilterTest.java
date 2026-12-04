package ar.edu.utn.donatrack.notificaciones.observabilidad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TrazaEnRespuestaFilterTest {

    @SuppressWarnings("unchecked")
    private static ObjectProvider<Tracer> proveedor(Tracer tracer) {
        ObjectProvider<Tracer> proveedor = mock(ObjectProvider.class);
        when(proveedor.getIfAvailable()).thenReturn(tracer);
        return proveedor;
    }

    @Test
    void agregaElTraceIdALaRespuestaCuandoHayTraza() throws Exception {
        Tracer tracer = mock(Tracer.class);
        Span span = mock(Span.class);
        TraceContext contexto = mock(TraceContext.class);
        when(tracer.currentSpan()).thenReturn(span);
        when(span.context()).thenReturn(contexto);
        when(contexto.traceId()).thenReturn("4bf92f3577b34da6a3ce929d0e0e4736");
        MockHttpServletResponse respuesta = new MockHttpServletResponse();

        new TrazaEnRespuestaFilter(proveedor(tracer))
                .doFilter(new MockHttpServletRequest("GET", "/api/ping"), respuesta, new MockFilterChain());

        assertThat(respuesta.getHeader(TrazaEnRespuestaFilter.ENCABEZADO)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    }

    @Test
    void sinTracerOSinSpanNoAgregaNadaYSigueLaCadena() throws Exception {
        MockHttpServletResponse sinTracer = new MockHttpServletResponse();
        new TrazaEnRespuestaFilter(proveedor(null))
                .doFilter(new MockHttpServletRequest("GET", "/"), sinTracer, new MockFilterChain());
        assertThat(sinTracer.getHeader(TrazaEnRespuestaFilter.ENCABEZADO)).isNull();

        MockHttpServletResponse sinSpan = new MockHttpServletResponse();
        new TrazaEnRespuestaFilter(proveedor(mock(Tracer.class)))
                .doFilter(new MockHttpServletRequest("GET", "/"), sinSpan, new MockFilterChain());
        assertThat(sinSpan.getHeader(TrazaEnRespuestaFilter.ENCABEZADO)).isNull();
    }
}
