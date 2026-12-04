package ar.edu.utn.donatrack.notificaciones.observabilidad;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DatosSensiblesTest {

    @Test
    void ocultaEmailsYConservaElDominio() {
        assertThat(DatosSensibles.contacto("ana.perez@example.org")).isEqualTo("a***@example.org");
        assertThat(DatosSensibles.depurar("No se pudo enviar a ana.perez@example.org por SMTP"))
                .isEqualTo("No se pudo enviar a a***@example.org por SMTP");
    }

    @Test
    void ocultaTelefonosSalvoLosDosUltimosDigitos() {
        assertThat(DatosSensibles.contacto("+5491155551234")).isEqualTo("***34");
        assertThat(DatosSensibles.depurar("Twilio rechazo el numero +5491155551234")).isEqualTo("Twilio rechazo el numero ***34");
    }

    @Test
    void noTocaIdentificadoresInternosNiFechas() {
        String texto = "Donacion 15 evento 3f2a9c1e-1111-2222-3333-444455556666 el 2026-12-03";
        assertThat(DatosSensibles.depurar(texto)).isEqualTo(texto);
    }

    @Test
    void ocultaTokensYContrasenas() {
        assertThat(DatosSensibles.depurar("Authorization: Bearer abcdef123456789"))
                .doesNotContain("abcdef123456789").contains("Bearer ***");
        assertThat(DatosSensibles.depurar("{\"password\":\"SuperSecreta99\"}")).doesNotContain("SuperSecreta99");
        assertThat(DatosSensibles.depurar("client_secret=abc123XYZ789")).doesNotContain("abc123XYZ789");
        assertThat(DatosSensibles.depurar("token eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxIn0.firma-123")).isEqualTo("token [jwt]");
    }

    @Test
    void aceptaNulosYVacios() {
        assertThat(DatosSensibles.depurar(null)).isEmpty();
        assertThat(DatosSensibles.contacto(" ")).isEqualTo("(sin contacto)");
        assertThat(DatosSensibles.contacto("12")).isEqualTo("***");
    }
}
