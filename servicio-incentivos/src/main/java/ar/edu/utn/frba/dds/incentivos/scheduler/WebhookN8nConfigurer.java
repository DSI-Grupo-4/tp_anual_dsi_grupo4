package ar.edu.utn.frba.dds.incentivos.scheduler;

import ar.edu.utn.frba.dds.incentivos.consultor.Consultor;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class WebhookN8nConfigurer implements ApplicationRunner {

    private final String webhookN8nUrl;
    private final ObjectProvider<ObservationRegistry> observaciones;

    public WebhookN8nConfigurer(@Value("${incentivos.webhook.n8n-url:}") String webhookN8nUrl,
                                ObjectProvider<ObservationRegistry> observaciones) {
        this.webhookN8nUrl = webhookN8nUrl;
        this.observaciones = observaciones;
    }

    @Override
    public void run(ApplicationArguments args) {
        Consultor.getInstance().configurarWebhookN8n(webhookN8nUrl);
        Consultor.getInstance().configurarObservaciones(observaciones.getIfAvailable());
    }
}
