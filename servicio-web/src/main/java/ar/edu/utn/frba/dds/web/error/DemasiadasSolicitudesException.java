package ar.edu.utn.frba.dds.web.error;

/**
 * La API respondió 429: el usuario superó su cupo de solicitudes (rate limiting).
 * Trae los segundos del header Retry-After para decirle cuánto esperar.
 */
public class DemasiadasSolicitudesException extends BackendException {

    private final long reintentarEnSegundos;

    public DemasiadasSolicitudesException(ServicioBackend servicio, String mensaje, long reintentarEnSegundos) {
        super(servicio, 429, mensaje, null);
        this.reintentarEnSegundos = reintentarEnSegundos;
    }

    /** Segundos a esperar según el backend; 0 si no mandó Retry-After. */
    public long getReintentarEnSegundos() {
        return reintentarEnSegundos;
    }
}
