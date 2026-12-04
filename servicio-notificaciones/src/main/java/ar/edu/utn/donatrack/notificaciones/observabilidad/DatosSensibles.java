package ar.edu.utn.donatrack.notificaciones.observabilidad;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Evita que los logs lleven datos personales o secretos (Entrega 7, persona 2).
 * Regla general: en los logs van identificadores internos (id de donación, de evento, de cuenta),
 * nunca emails, teléfonos, textos de mensajes, contraseñas ni tokens. Cuando un mensaje de
 * excepción de terceros pueda traerlos (SMTP, Twilio, Keycloak), se pasa por {@link #depurar}.
 */
public final class DatosSensibles {

    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");
    private static final Pattern TELEFONO = Pattern.compile("(?<![\\w-])\\+?\\d{8,15}(?![\\w-])");
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*");
    private static final Pattern SECRETO = Pattern.compile(
            "(?i)(bearer\\s+|\"?(?:access_token|refresh_token|id_token|client_secret|password|contrasena)\"?\\s*[:=]\\s*\"?)[A-Za-z0-9._~+/=-]{6,}");

    private DatosSensibles() {
    }

    /** Oculta emails, teléfonos, JWT y valores de password/token/secret de un texto libre. */
    public static String depurar(String texto) {
        if (texto == null) {
            return "";
        }
        String limpio = JWT.matcher(texto).replaceAll("[jwt]");
        limpio = SECRETO.matcher(limpio).replaceAll(r -> Matcher.quoteReplacement(r.group(1) + "***"));
        limpio = EMAIL.matcher(limpio).replaceAll(r -> Matcher.quoteReplacement(contacto(r.group())));
        return TELEFONO.matcher(limpio).replaceAll(r -> Matcher.quoteReplacement(contacto(r.group())));
    }

    /** a***@dominio.org para emails; ***21 (últimos dos dígitos) para teléfonos; *** para el resto. */
    public static String contacto(String valor) {
        if (valor == null || valor.isBlank()) {
            return "(sin contacto)";
        }
        int arroba = valor.indexOf('@');
        if (arroba > 0) {
            return valor.charAt(0) + "***" + valor.substring(arroba);
        }
        String digitos = valor.replaceAll("\\D", "");
        return digitos.length() >= 4 ? "***" + digitos.substring(digitos.length() - 2) : "***";
    }
}
