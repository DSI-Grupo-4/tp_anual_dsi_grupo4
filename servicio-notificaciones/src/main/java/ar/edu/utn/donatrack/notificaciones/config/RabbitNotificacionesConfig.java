package ar.edu.utn.donatrack.notificaciones.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import ar.edu.utn.donatrack.notificaciones.observabilidad.DatosSensibles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitNotificacionesConfig {

    public static final String EXCHANGE = "donatrack.notificaciones";
    public static final String QUEUE = "donatrack.notificaciones.solicitadas";
    public static final String ROUTING_KEY = "notificacion.solicitada";
    public static final String DEAD_LETTER_EXCHANGE = "donatrack.notificaciones.dlx";
    public static final String DEAD_LETTER_QUEUE = "donatrack.notificaciones.fallidas";

    @Bean
    DirectExchange notificacionesExchange() {
        return new DirectExchange(EXCHANGE, true, false);
    }

    @Bean
    DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    Queue notificacionesQueue() {
        return QueueBuilder.durable(QUEUE)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(ROUTING_KEY)
                .build();
    }

    @Bean
    Queue deadLetterQueue() {
        return QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
    }

    @Bean
    Binding notificacionesBinding(Queue notificacionesQueue, DirectExchange notificacionesExchange) {
        return BindingBuilder.bind(notificacionesQueue).to(notificacionesExchange).with(ROUTING_KEY);
    }

    @Bean
    Binding deadLetterBinding(Queue deadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(deadLetterQueue).to(deadLetterExchange).with(ROUTING_KEY);
    }

    private static final Logger logger = LoggerFactory.getLogger(RabbitNotificacionesConfig.class);

    /**
     * Qué pasa cuando se agotan los reintentos: el mensaje va a la cola de fallidos (igual que antes)
     * y queda un ERROR con la traza de la operación. El recuperador por defecto de Spring AMQP
     * escribe el comienzo del cuerpo del mensaje, que acá es el texto de la notificación.
     */
    @Bean
    MessageRecoverer recuperadorDeMensajes() {
        return (mensaje, causa) -> {
            logger.error("Reintentos agotados: la notificación (clave {}, entrega {}) pasa a la cola de fallidos. Causa: {}",
                    mensaje.getMessageProperties().getReceivedRoutingKey(),
                    mensaje.getMessageProperties().getDeliveryTag(),
                    DatosSensibles.depurar(causa == null ? null : causa.getMessage()));
            throw new AmqpRejectAndDontRequeueException("Reintentos agotados", causa);
        };
    }

    @Bean
    MessageConverter rabbitMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
