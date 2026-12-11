package ar.edu.utn.frba.dds.incentivos;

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
                title = "DonaTrack - Servicio de Incentivos",
                version = "1.0",
                description = "Analítica de la actividad de las personas donantes y sistema de recompensas: métricas por donante, "
                        + "misiones disponibles, insignias obtenidas y su visibilidad, y ranking mensual de donantes."),
        security = @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "keycloak", scopes = "openid"))
@EnableScheduling
public class ServicioIncentivosApplication {

    public static void main(String[] args) {
        SpringApplication.run(
                ServicioIncentivosApplication.class,
                args
        );
    }
}
