package ar.edu.utn.donatrack.notificaciones.ratelimit;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Registra el filtro de límite de solicitudes como filtro de servlet, justo después
 * de la cadena de Spring Security (orden -100): así ve la identidad del token sin
 * tener que modificar SeguridadApiConfig.
 *
 * Con donatrack.rate-limit.habilitado=false no se crea (los tests de Maven lo apagan
 * desde el pom raíz para que las suites no compartan el cupo).
 */
@Configuration
@EnableConfigurationProperties(LimiteSolicitudesProperties.class)
@ConditionalOnProperty(prefix = "donatrack.rate-limit", name = "habilitado", havingValue = "true", matchIfMissing = true)
public class LimiteSolicitudesConfig {

    @Bean
    FilterRegistrationBean<LimiteSolicitudesFilter> filtroLimiteSolicitudes(LimiteSolicitudesProperties propiedades,
                                                                           MeterRegistry registry) {
        var registro = new FilterRegistrationBean<>(
                new LimiteSolicitudesFilter(propiedades, new LimitadorSolicitudes(), registry));
        registro.setName("limiteSolicitudes");
        registro.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER + 1);
        registro.addUrlPatterns("/*");
        return registro;
    }
}
