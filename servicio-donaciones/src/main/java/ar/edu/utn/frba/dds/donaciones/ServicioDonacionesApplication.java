package ar.edu.utn.frba.dds.donaciones;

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
                title = "DonaTrack - Servicio de Donaciones",
                version = "1.0",
                description = "Gestión de personas donantes (humanas y jurídicas, con importación masiva por CSV), entidades "
                        + "beneficiarias y sus necesidades, y donaciones con la trazabilidad de sus estados. Incluye la asignación "
                        + "de donaciones a entidades, el envío de lotes al servicio de logística, el alta de cuentas de usuario y "
                        + "las consultas del panel de administración. Además de esta API REST, el servicio expone una API GraphQL en "
                        + "/graphql."),
        security = @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "keycloak", scopes = "openid"))
@EnableScheduling
public class ServicioDonacionesApplication {

    public static void main(String[] args) {
        SpringApplication.run(
                ServicioDonacionesApplication.class,
                args
        );
    }
}

