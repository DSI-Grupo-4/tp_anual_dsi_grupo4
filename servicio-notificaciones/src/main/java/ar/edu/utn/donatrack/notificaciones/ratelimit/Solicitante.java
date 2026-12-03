package ar.edu.utn.donatrack.notificaciones.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Quién hace la solicitud, para elegir su balde de fichas.
 * <ul>
 *   <li>USUARIO: token de Keycloak de una persona → clave por {@code sub} (id estable del usuario).</li>
 *   <li>SERVICIO: token client_credentials (usuario {@code service-account-<cliente>}) → clave por cliente.</li>
 *   <li>ANONIMO: sin token (endpoints públicos o seguridad deshabilitada) → clave por IP de origen.</li>
 * </ul>
 * El filtro corre después de Spring Security, así que el token ya está validado.
 */
record Solicitante(Tipo tipo, String id) {

    enum Tipo {
        USUARIO, SERVICIO, ANONIMO;

        String etiqueta() {
            return name().toLowerCase();
        }
    }

    String clave() {
        return tipo.etiqueta() + ":" + id;
    }

    static Solicitante de(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
            Jwt jwt = token.getToken();
            String usuario = jwt.getClaimAsString("preferred_username");
            String cliente = jwt.getClaimAsString("azp");
            if (cliente != null && ("service-account-" + cliente).equals(usuario)) {
                return new Solicitante(Tipo.SERVICIO, cliente);
            }
            if (jwt.getSubject() != null) {
                return new Solicitante(Tipo.USUARIO, jwt.getSubject());
            }
        }
        // No se usa X-Forwarded-For: lo puede inventar el cliente. Si se agrega un proxy
        // delante, configurar server.forward-headers-strategy para que remoteAddr sea la IP real.
        return new Solicitante(Tipo.ANONIMO, request.getRemoteAddr());
    }
}
