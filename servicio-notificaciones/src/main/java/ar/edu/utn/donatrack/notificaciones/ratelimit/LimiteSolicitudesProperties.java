package ar.edu.utn.donatrack.notificaciones.ratelimit;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración de donatrack.rate-limit.* (ver application.properties).
 * Cada categoría tiene su propio cupo: capacidad de solicitudes por período.
 */
@ConfigurationProperties(prefix = "donatrack.rate-limit")
public class LimiteSolicitudesProperties {

    private boolean habilitado = true;
    /** GET, HEAD y OPTIONS de usuarios o anónimos. */
    private Limite lectura = new Limite(120, Duration.ofMinutes(1));
    /** POST, PUT, PATCH y DELETE de usuarios o anónimos. */
    private Limite escritura = new Limite(30, Duration.ofMinutes(1));
    /** POST /graphql: una consulta puede ser cara, así que tiene un cupo propio y menor que lectura. */
    private Limite graphql = new Limite(30, Duration.ofMinutes(1));
    /** Tokens client_credentials de otros servicios (servicio-web, servicio-incentivos...). */
    private Limite servicio = new Limite(1200, Duration.ofMinutes(1));
    /** Rutas que nunca se limitan (patrones de AntPathMatcher). */
    private List<String> excluidos = new ArrayList<>(List.of("/actuator/**", "/ping", "/error"));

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

    public Limite getGraphql() {
        return graphql;
    }

    public void setGraphql(Limite graphql) {
        this.graphql = graphql;
    }

    public Limite getServicio() {
        return servicio;
    }

    public void setServicio(Limite servicio) {
        this.servicio = servicio;
    }

    public List<String> getExcluidos() {
        return excluidos;
    }

    public void setExcluidos(List<String> excluidos) {
        this.excluidos = excluidos;
    }

    Limite de(Categoria categoria) {
        return switch (categoria) {
            case LECTURA -> lectura;
            case ESCRITURA -> escritura;
            case GRAPHQL -> graphql;
            case SERVICIO -> servicio;
        };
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

    /** Tipo de operación: decide qué cupo se consume. */
    enum Categoria {
        LECTURA, ESCRITURA, GRAPHQL, SERVICIO;

        String etiqueta() {
            return name().toLowerCase();
        }
    }
}
