package ar.edu.utn.donatrack.notificaciones.observabilidad;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.*;
import static org.assertj.core.api.Assertions.assertThat;

@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
@SpringBootTest(classes = SeguridadMetricasTest.App.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties = {"observabilidad.metrics-token=token-prueba", "spring.config.import=", "management.health.defaults.enabled=false",
 "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration,org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration,org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration"})
class SeguridadMetricasTest {
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import(SeguridadMetricas.class)
    static class App { }
    @Autowired TestRestTemplate client;
    @Test void metricasRequierenTokenAunqueNoHayaLogin() {
        assertThat(client.getForEntity("/actuator/prometheus", String.class).getStatusCode().value()).isEqualTo(401);
        HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth("incorrecto");
        assertThat(client.exchange("/actuator/prometheus", HttpMethod.GET, new HttpEntity<>(headers), String.class).getStatusCode().value()).isEqualTo(401);
        headers.setBearerAuth("token-prueba");
        var response = client.exchange("/actuator/prometheus", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("jvm_memory_used_bytes", "application=", "environment=");
    }
    @Test void soloSaludEsPublica() {
        assertThat(client.getForEntity("/actuator/health", String.class).getStatusCode().value()).isEqualTo(200);
        assertThat(client.getForEntity("/actuator/env", String.class).getStatusCode().value()).isEqualTo(401);
    }
}
