package ar.edu.utn.donatrack.notificaciones.strategy;

import ar.edu.utn.donatrack.notificaciones.model.Notificacion;
import ar.edu.utn.donatrack.notificaciones.observabilidad.DatosSensibles;
import ar.edu.utn.donatrack.notificaciones.proveedores.TwilioCliente;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component("smsNotificador")
public class SmsNotificador implements Notificador {

    private static final Logger logger = LoggerFactory.getLogger(SmsNotificador.class);

    private final TwilioCliente twilio;

    public SmsNotificador(TwilioCliente twilio) {
        this.twilio = twilio;
    }

    @Override
    public void enviarNotificacion(Notificacion notificacion) {
        if (!twilio.puedeEnviarSms()) {
            // Ni el teléfono completo ni el texto del mensaje van al log.
            logger.info("Simulando SMS a {} (sin número de Twilio para SMS, {} caracteres)",
                    DatosSensibles.contacto(notificacion.getContacto()), (notificacion.getMensaje() == null ? 0 : notificacion.getMensaje().length()));
            return;
        }
        String sid = twilio.enviarSms(notificacion.getContacto(), notificacion.getMensaje());
        logger.info("SMS enviado a {} (Twilio SID {})", DatosSensibles.contacto(notificacion.getContacto()), sid);
    }
}