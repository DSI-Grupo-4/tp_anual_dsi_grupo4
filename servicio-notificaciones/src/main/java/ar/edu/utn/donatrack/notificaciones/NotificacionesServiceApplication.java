package ar.edu.utn.donatrack.notificaciones;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@io.swagger.v3.oas.annotations.security.SecurityScheme(
        name = "keycloak", type = io.swagger.v3.oas.annotations.enums.SecuritySchemeType.OAUTH2,
        flows = @io.swagger.v3.oas.annotations.security.OAuthFlows(
                authorizationCode = @io.swagger.v3.oas.annotations.security.OAuthFlow(
                        authorizationUrl = "${donatrack.seguridad.keycloak-url}/realms/donatrack/protocol/openid-connect/auth",
                        tokenUrl = "${donatrack.seguridad.keycloak-url}/realms/donatrack/protocol/openid-connect/token",
                        scopes = @io.swagger.v3.oas.annotations.security.OAuthScope(name = "openid", description = "Cuenta de DonaTrack"))))
@io.swagger.v3.oas.annotations.OpenAPIDefinition(
        info = @io.swagger.v3.oas.annotations.info.Info(
                title = "DonaTrack - Servicio de Notificaciones",
                version = "1.0",
                description = "Envío de notificaciones por email, SMS y WhatsApp, según el medio de contacto de cada destinatario, y "
                        + "registro de las notificaciones enviadas. Los demás servicios le envían los eventos de forma asincrónica a "
                        + "través de una cola de mensajes; esta API permite además enviar y consultar notificaciones directamente."),
        security = @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "keycloak", scopes = "openid"))
public class NotificacionesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificacionesServiceApplication.class, args);
    }
}
