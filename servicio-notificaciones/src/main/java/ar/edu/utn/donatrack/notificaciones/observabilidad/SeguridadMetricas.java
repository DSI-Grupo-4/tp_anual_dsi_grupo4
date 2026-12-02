package ar.edu.utn.donatrack.notificaciones.observabilidad;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** Seguridad independiente de los roles y de SEGURIDAD_HABILITADA. */
@Configuration
public class SeguridadMetricas {
    @Bean
    @Order(0)
    SecurityFilterChain seguridadActuator(HttpSecurity http,
            @Value("${observabilidad.metrics-token:}") String token) throws Exception {
        return http.securityMatcher("/actuator/**")
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                    .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                    .requestMatchers(HttpMethod.GET, "/actuator/prometheus").access((authentication, context) -> {
                        String header = context.getRequest().getHeader("Authorization");
                        boolean valido = !token.isBlank() && header != null && MessageDigest.isEqual(
                            ("Bearer " + token).getBytes(StandardCharsets.UTF_8), header.getBytes(StandardCharsets.UTF_8));
                        return new AuthorizationDecision(valido);
                    })
                    .anyRequest().denyAll())
                .exceptionHandling(errors -> errors
                    .authenticationEntryPoint((request, response, exception) -> response.sendError(401))
                    .accessDeniedHandler((request, response, exception) -> response.sendError(403)))
                .build();
    }
}
