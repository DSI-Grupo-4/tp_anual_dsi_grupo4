package ar.edu.utn.frba.dds.web.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración de donatrack.rate-limit.* del cliente web (ver application.properties).
 * El front es el punto de entrada de los navegadores: acá se limita a cada visitante.
 * Las llamadas a las APIs las hace el servidor web, y los backends las limitan aparte.
 */
@ConfigurationProperties(prefix = "donatrack.rate-limit")
public class LimiteSolicitudesProperties {

    private boolean habilitado = true;
    /** Navegación: GET, HEAD y OPTIONS. */
    private Limite lectura = new Limite(120, Duration.ofMinutes(1));
    /** Envío de formularios: POST, PUT, PATCH y DELETE. */
    private Limite escritura = new Limite(30, Duration.ofMinutes(1));
    /** Rutas que nunca se limitan: recursos estáticos, salud/métricas y la propia página de error. */
    private List<String> excluidos = new ArrayList<>(List.of(
            "/actuator/**", "/error", "/css/**", "/js/**", "/img/**", "/fonts/**", "/ejemplos/**", "/favicon.ico"));

    public boolean isHabilitado() {
        return habilitado;
    }

    public void setHabilitado(boolean habilitado) {
        this.habilitado = habilitado;
    }

    public Limite getLectura() {
        return lectura;
    }

    public void setLectura(Limite lectura) {
        this.lectura = lectura;
    }

    public Limite getEscritura() {
        return escritura;
    }

    public void setEscritura(Limite escritura) {
        this.escritura = escritura;
    }

    public List<String> getExcluidos() {
        return excluidos;
    }

    public void setExcluidos(List<String> excluidos) {
        this.excluidos = excluidos;
    }

    Limite de(Categoria categoria) {
        return categoria == Categoria.LECTURA ? lectura : escritura;
    }

    public static class Limite {

        private int capacidad;
        private Duration periodo;

        public Limite() {
        }

        public Limite(int capacidad, Duration periodo) {
            this.capacidad = capacidad;
            this.periodo = periodo;
        }

        public int getCapacidad() {
            return capacidad;
        }

        public void setCapacidad(int capacidad) {
            this.capacidad = capacidad;
        }

        public Duration getPeriodo() {
            return periodo;
        }

        public void setPeriodo(Duration periodo) {
            this.periodo = periodo;
        }
    }

    enum Categoria {
        LECTURA, ESCRITURA;

        String etiqueta() {
            return name().toLowerCase();
        }
    }
}
