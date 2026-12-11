package ar.edu.utn.frba.dds.logistica;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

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
                title = "DonaTrack - Servicio de Logística",
                version = "1.0",
                description = "Gestión de la flota de camiones y choferes, recepción de lotes de donaciones a entregar, planificación de "
                        + "rutas mediante un servicio externo (con URL de callback), inicio de rutas, confirmación de entregas por "
                        + "parada con fotos, ubicación de los camiones en tiempo real y seguimiento de las rutas. Los eventos "
                        + "logísticos quedan disponibles para que los consuma el servicio de donaciones."),
        security = @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "keycloak", scopes = "openid"))
@EnableScheduling
public class ServicioLogisticaApplication {

    public static void main(String[] args) {
        SpringApplication.run(
                ServicioLogisticaApplication.class,
                args
        );
    }
}
