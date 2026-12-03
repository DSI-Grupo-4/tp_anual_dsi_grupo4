package ar.edu.utn.frba.dds.web.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Visitante del cliente web, para elegir su balde de fichas.
 * Con sesión iniciada se identifica por el {@code sub} de Keycloak (el mismo que ven
 * los backends); sin sesión, por la IP de origen.
 */
record Solicitante(Tipo tipo, String id) {

    enum Tipo {
        USUARIO, ANONIMO;

        String etiqueta() {
            return name().toLowerCase();
        }
    }

    String clave() {
        return tipo.etiqueta() + ":" + id;
    }

    static Solicitante de(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof OAuth2AuthenticationToken token && token.isAuthenticated()) {
            String id = token.getPrincipal() instanceof OidcUser oidc && oidc.getSubject() != null
                    ? oidc.getSubject()
                    : token.getName();
            return new Solicitante(Tipo.USUARIO, id);
        }
        // No se usa X-Forwarded-For: lo puede inventar el cliente. Si se agrega un proxy
        // delante, configurar server.forward-headers-strategy para que remoteAddr sea la IP real.
        return new Solicitante(Tipo.ANONIMO, request.getRemoteAddr());
    }
}
