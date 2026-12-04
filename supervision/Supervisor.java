import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Supervisor de los servicios Java de DonaTrack.
 *
 * Arranca los servicios, los sondea y los reinicia cuando corresponde. Tambien
 * vigila la salud de los contenedores de infraestructura, porque Docker define
 * healthchecks pero no reinicia por "unhealthy". Es un solo archivo y se
 * ejecuta sin compilar aparte:
 *
 *   java supervision/Supervisor.java            arranca y supervisa
 *   java supervision/Supervisor.java estado     informa y termina
 *   java supervision/Supervisor.java --sin-keycloak
 *
 * Por que esta escrito en Java y no sobre un mecanismo del sistema operativo:
 * el equipo trabaja en Windows y en Linux, y las pruebas se corren en la
 * maquina de cada integrante. Un supervisor atado a un solo sistema dejaria a
 * parte del equipo sin poder reproducir las pruebas de recuperacion. Java ya es
 * un requisito duro del proyecto, de modo que esta pieza corre igual en los dos
 * sistemas y la politica de reinicios se escribe y se verifica una sola vez.
 *
 * En un servidor Linux no se reemplaza por unidades por servicio: alcanza una
 * sola unidad que mantenga vivo a este proceso.
 */
public final class Supervisor {

    // ------------------------------------------------------------------
    // Servicios y puertos. Mismo reparto que los lanzadores del repo:
    // donaciones y logistica declaran 8080 en sus propiedades, y el puerto se
    // asigna por linea de comandos para no tocarlas.
    // ------------------------------------------------------------------
    record Servicio(String nombre, int puerto) { }

    static final List<Servicio> SERVICIOS = List.of(
            new Servicio("servicio-donaciones", 8080),
            new Servicio("servicio-logistica", 8083),
            new Servicio("servicio-incentivos", 8081),
            new Servicio("servicio-notificaciones", 8082),
            new Servicio("servicio-web", 8085));

    // ------------------------------------------------------------------
    // Contenedores supervisados.
    //
    // Solo los que declaran healthcheck en docker-compose.integration.yml: sin
    // sonda no hay nada que evaluar. Docker define healthchecks pero NO
    // reinicia por "unhealthy" -- ni unless-stopped ni always reaccionan a eso,
    // solo a que el proceso del contenedor termine. Ese es el hueco que se
    // cubre aca.
    //
    // Un contenedor es la dependencia, no el dependiente: cuando queda
    // unhealthy, reiniciarlo SI es la accion correcta. Es la diferencia con un
    // servicio cuyo readiness cae, donde reiniciar no arregla nada.
    // ------------------------------------------------------------------

    static final List<String> CONTENEDORES = lista("DONATRACK_SUP_CONTENEDORES_LISTA",
            "donatrack-mysql",
            "donatrack-mongo",
            "donatrack-rabbitmq",
            "donatrack-keycloak");

    /** Se puede apagar del todo; y se apaga solo si no hay docker en el PATH. */
    static final boolean SUPERVISAR_CONTENEDORES = entero("DONATRACK_SUP_CONTENEDORES", 1) != 0;

    // ------------------------------------------------------------------
    // Politica. Cada valor se puede pisar por variable de entorno para poder
    // probar el comportamiento sin editar el archivo.
    // ------------------------------------------------------------------

    /** Cada cuanto se repite la pasada de supervision. */
    static final long PASO_SEG = entero("DONATRACK_SUP_PASO", 10);

    /**
     * Margen desde el arranque antes de empezar a sondear. Un servicio recien
     * iniciado todavia no responde, y sondearlo antes lo haria reiniciar en un
     * bucle que nunca termina de arrancar.
     */
    static final long GRACIA_SEG = entero("DONATRACK_SUP_GRACIA", 90);

    /**
     * Sondeos fallidos seguidos antes de reiniciar. Mas de uno para no actuar
     * ante un tiempo de espera aislado.
     */
    static final int UMBRAL_FALLOS = (int) entero("DONATRACK_SUP_UMBRAL", 3);

    /** Separacion entre reinicios: da margen a que una dependencia vuelva. */
    static final long ESPERA_REINICIO_SEG = entero("DONATRACK_SUP_ESPERA", 15);

    /** Tope de arranques dentro de la ventana: es el cortacircuitos. */
    static final int TOPE_ARRANQUES = (int) entero("DONATRACK_SUP_TOPE", 3);

    static final long VENTANA_TOPE_SEG = entero("DONATRACK_SUP_VENTANA", 300);

    /** Tiempo maximo de cada sondeo. */
    static final long TIMEOUT_SONDA_SEG = entero("DONATRACK_SUP_TIMEOUT", 5);

    /** Espera maxima por un apagado ordenado antes de forzarlo. */
    static final long TIMEOUT_APAGADO_SEG = entero("DONATRACK_SUP_APAGADO", 30);

    // ------------------------------------------------------------------
    // Variables que no deben llegar a un servicio. Son credenciales que solo
    // necesita Compose para configurar Keycloak: el administrador del realm, el
    // acceso a su base, los secrets de los otros clientes y las de Google.
    // Se replica la regla de los lanzadores, y abajo hay una guarda que corta
    // el arranque si alguna sobrevive, para que las dos listas no puedan
    // separarse en silencio.
    // ------------------------------------------------------------------
    static final Set<String> PROHIBIDAS = Set.of(
            "KEYCLOAK_ADMIN_USERNAME",
            "KEYCLOAK_ADMIN_PASSWORD",
            "KEYCLOAK_ADMIN_PASSWORD_PREVIOUS",
            "KEYCLOAK_DB_PASSWORD",
            "KEYCLOAK_DB_ROOT_PASSWORD",
            "KEYCLOAK_WEB_CLIENT_SECRET",
            "KEYCLOAK_DONACIONES_CLIENT_SECRET",
            "KEYCLOAK_INCENTIVOS_CLIENT_SECRET",
            "GOOGLE_CLIENT_ID",
            "GOOGLE_CLIENT_SECRET");

    /** De que variable sale el KEYCLOAK_CLIENT_SECRET de cada servicio. */
    static final Map<String, String> SECRETO_DE = Map.of(
            "servicio-web", "KEYCLOAK_WEB_CLIENT_SECRET",
            "servicio-donaciones", "KEYCLOAK_DONACIONES_CLIENT_SECRET",
            "servicio-incentivos", "KEYCLOAK_INCENTIVOS_CLIENT_SECRET");

    // ------------------------------------------------------------------
    // Rutas
    // ------------------------------------------------------------------
    static final Path RAIZ = Path.of("").toAbsolutePath().normalize();
    static final Path DIR_LOGS = RAIZ.resolve("logs");
    static final Path DIR_PIDS = RAIZ.resolve(".pids");
    /** Donde los servicios escriben el log JSON que Alloy manda a Loki. */
    static final Path DIR_LOGS_SERVICIOS =
            RAIZ.resolve("observabilidad").resolve(".runtime").resolve("logs");
    static final Path ENV_KEYCLOAK = RAIZ.resolve("keycloak").resolve(".env");
    static final Path BITACORA = DIR_LOGS.resolve("supervisor.log");
    static final Path PID_SUPERVISOR = DIR_PIDS.resolve("supervisor.pid");

    static final DateTimeFormatter RELOJ = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(TIMEOUT_SONDA_SEG))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** Estado vivo de un servicio supervisado. */
    static final class Estado {
        ProcessHandle handle;
        long arrancadoEn;
        int fallosLiveness;
        final Deque<Long> arranques = new ArrayDeque<>();
        boolean agotado;
        long reiniciarNoAntesDe;
        /** Cuando se le pidio terminar, 0 si no se le pidio. */
        long pedidoDetenerEn;
    }

    /**
     * Estado vivo de un contenedor supervisado. Mas chico que el de un
     * servicio: el contenedor no lo arranca este supervisor, solo se lo
     * reinicia, asi que no hay handle ni apagado en curso que seguir.
     */
    static final class EstadoContenedor {
        int fallosSalud;
        final Deque<Long> reinicios = new ArrayDeque<>();
        boolean agotado;
        long reiniciarNoAntesDe;
    }

    static final Map<String, Estado> ESTADOS = new LinkedHashMap<>();
    static final Map<String, EstadoContenedor> ESTADOS_CONTENEDOR = new LinkedHashMap<>();

    /**
     * Ultimo evento registrado por nombre. La bitacora escribe una linea solo
     * cuando el evento cambia; una por pasada daria miles de lineas iguales.
     */
    static final Map<String, String> ULTIMO_EVENTO = new LinkedHashMap<>();

    static volatile boolean corriendo = true;
    static boolean dockerDisponible;

    // ==================================================================
    public static void main(String[] args) throws Exception {
        boolean sinKeycloak = false;
        String comando = "arrancar";
        for (String a : args) {
            if ("--sin-keycloak".equals(a)) {
                sinKeycloak = true;
            } else if (!a.startsWith("-")) {
                comando = a.toLowerCase(Locale.ROOT);
            }
        }

        Files.createDirectories(DIR_LOGS);
        Files.createDirectories(DIR_PIDS);

        switch (comando) {
            case "estado" -> { informar(); return; }
            case "arrancar", "start" -> { }
            default -> {
                System.err.println("Comando desconocido: " + comando);
                System.err.println("Uso: java supervision/Supervisor.java [arrancar|estado] [--sin-keycloak]");
                System.exit(2);
            }
        }

        boolean conAuth = !sinKeycloak && Files.isRegularFile(ENV_KEYCLOAK);

        if (otroSupervisorVivo()) {
            System.err.println("Ya hay un supervisor corriendo (ver " + PID_SUPERVISOR + ").");
            System.err.println("Pararlo antes de arrancar otro: dos supervisores sobre los mismos");
            System.err.println("procesos se pisan y los reinicios se duplican.");
            System.exit(1);
        }

        System.out.println("Supervisor de DonaTrack");
        System.out.println("  raiz:        " + RAIZ);
        System.out.println("  seguridad:   " + (conAuth ? "habilitada (keycloak/.env presente)" : "deshabilitada"));
        System.out.printf("  politica:    gracia %ds, %d fallos seguidos, espera %ds, tope %d arranques/%ds%n",
                GRACIA_SEG, UMBRAL_FALLOS, ESPERA_REINICIO_SEG, TOPE_ARRANQUES, VENTANA_TOPE_SEG);
        System.out.println("  alcance:     " + SERVICIOS.size() + " procesos Java"
                + (SUPERVISAR_CONTENEDORES ? " y " + CONTENEDORES.size() + " contenedores" : ""));
        System.out.println("  bitacora:    " + BITACORA);
        System.out.println();

        Files.writeString(PID_SUPERVISOR, String.valueOf(ProcessHandle.current().pid()));
        Runtime.getRuntime().addShutdownHook(new Thread(Supervisor::apagar));

        for (Servicio s : SERVICIOS) {
            ESTADOS.put(s.nombre(), new Estado());
            adoptarOArrancar(s, conAuth);
        }

        dockerDisponible = SUPERVISAR_CONTENEDORES && hayDocker();
        if (SUPERVISAR_CONTENEDORES && !dockerDisponible) {
            System.out.println();
            System.out.println("  Sin docker en el PATH: no se supervisan los contenedores.");
            System.out.println("  Los servicios Java se supervisan igual.");
        } else if (dockerDisponible) {
            for (String c : CONTENEDORES) {
                ESTADOS_CONTENEDOR.put(c, new EstadoContenedor());
            }
        }

        System.out.println();
        System.out.println("Supervisando. Ctrl+C para parar los servicios y salir.");

        while (corriendo) {
            Thread.sleep(PASO_SEG * 1000L);
            if (!corriendo) {
                break;
            }
            for (Servicio s : SERVICIOS) {
                try {
                    pasada(s, conAuth);
                } catch (RuntimeException e) {
                    registrar(s.nombre(), "error-" + e.getClass().getSimpleName(),
                            "error en la pasada de supervision: " + e);
                }
            }
            if (dockerDisponible) {
                for (String c : CONTENEDORES) {
                    try {
                        pasadaContenedor(c);
                    } catch (RuntimeException e) {
                        registrar(c, "error-" + e.getClass().getSimpleName(),
                                "error en la pasada de supervision: " + e);
                    }
                }
            }
        }
    }

    // ==================================================================
    // Una pasada de supervision sobre un contenedor
    // ==================================================================

    /** Lo que dice docker del contenedor, reducido a lo que hay que decidir. */
    enum Salud { AUSENTE, PARADO, ARRANCANDO, SANO, ENFERMO, SIN_SONDA }

    static void pasadaContenedor(String nombre) {
        EstadoContenedor e = ESTADOS_CONTENEDOR.get(nombre);
        if (e == null || e.agotado) {
            return;
        }

        Salud salud = saludContenedor(nombre);

        switch (salud) {
            case AUSENTE -> {
                // No existe. Levantarlo es tarea de los lanzadores, que saben
                // de compose, de perfiles y de orden de arranque; crear un
                // contenedor desde aca seria duplicar esa decision.
                registrar(nombre, "ausente", "el contenedor no existe. Lo levanta ./run-servicios.sh up");
                e.fallosSalud = 0;
            }
            case PARADO -> {
                // Parado a proposito (docker stop) o caido con su politica de
                // reinicio agotada. NO se arranca: si alguien lo paro para
                // probar algo, volver a levantarlo seria pelearle. Que la
                // dependencia falte ya lo avisa readiness del servicio.
                registrar(nombre, "parado", "el contenedor esta parado. No se arranca desde aca");
                e.fallosSalud = 0;
            }
            case ARRANCANDO, SIN_SONDA -> e.fallosSalud = 0;
            case SANO -> {
                registrar(nombre, "sano", "el contenedor responde a su healthcheck");
                e.fallosSalud = 0;
            }
            case ENFERMO -> enfermo(nombre, e);
        }
    }

    /**
     * Un contenedor unhealthy se reinicia con la misma politica que un servicio
     * colgado: varios fallos seguidos, separacion entre reinicios y tope por
     * ventana. Docker no hace nada ante unhealthy, asi que sin esto el
     * contenedor se queda enfermo hasta que alguien lo mire.
     */
    static void enfermo(String nombre, EstadoContenedor e) {
        if (e.reiniciarNoAntesDe != 0 && ahora() < e.reiniciarNoAntesDe) {
            return;
        }

        e.fallosSalud++;
        if (e.fallosSalud < UMBRAL_FALLOS) {
            registrar(nombre, "enfermo-" + e.fallosSalud,
                    "healthcheck en unhealthy (" + e.fallosSalud + "/" + UMBRAL_FALLOS
                            + "). En observacion, todavia no se reinicia");
            return;
        }

        long ahora = ahora();
        while (!e.reinicios.isEmpty() && ahora - e.reinicios.peekFirst() > VENTANA_TOPE_SEG) {
            e.reinicios.pollFirst();
        }
        if (e.reinicios.size() >= TOPE_ARRANQUES) {
            e.agotado = true;
            registrar(nombre, "agotado",
                    "agoto el tope de " + TOPE_ARRANQUES + " reinicios en " + VENTANA_TOPE_SEG
                            + "s y NO se reinicia automaticamente. Hace falta revisarlo a mano");
            return;
        }

        registrar(nombre, "reiniciando",
                "unhealthy en " + UMBRAL_FALLOS + " pasadas seguidas. Reiniciando el contenedor");
        if (docker("restart", nombre) == 0) {
            e.reinicios.addLast(ahora);
            e.fallosSalud = 0;
            // Separacion entre reinicios, y margen para que el healthcheck
            // vuelva a evaluarse: recien reiniciado va a estar en "starting".
            e.reiniciarNoAntesDe = ahora + ESPERA_REINICIO_SEG + GRACIA_SEG;
            registrar(nombre, "reiniciado",
                    "reiniciado (" + e.reinicios.size() + "/" + TOPE_ARRANQUES + " de la ventana)");
        } else {
            registrar(nombre, "fallo-reinicio", "no se pudo reiniciar el contenedor");
        }
    }

    static Salud saludContenedor(String nombre) {
        String plantilla = "{{.State.Status}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}}";
        String salida = dockerSalida("inspect", "--format", plantilla, nombre);
        if (salida == null || salida.isBlank()) {
            return Salud.AUSENTE;
        }
        String[] partes = salida.trim().split("\\|", 2);
        String estado = partes[0];
        String sonda = partes.length > 1 ? partes[1] : "-";
        if (!"running".equals(estado)) {
            return Salud.PARADO;
        }
        return switch (sonda) {
            case "healthy" -> Salud.SANO;
            case "unhealthy" -> Salud.ENFERMO;
            case "starting" -> Salud.ARRANCANDO;
            default -> Salud.SIN_SONDA;
        };
    }

    static boolean hayDocker() {
        return dockerSalida("version", "--format", "{{.Server.Version}}") != null;
    }

    /** Corre docker y devuelve su salida, o null si fallo. */
    static String dockerSalida(String... args) {
        List<String> comando = new ArrayList<>();
        comando.add("docker");
        comando.addAll(List.of(args));
        try {
            Process p = new ProcessBuilder(comando)
                    .redirectErrorStream(false)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            String salida = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(TIMEOUT_SONDA_SEG * 2, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? salida : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static int docker(String... args) {
        List<String> comando = new ArrayList<>();
        comando.add("docker");
        comando.addAll(List.of(args));
        try {
            Process p = new ProcessBuilder(comando)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            // Un restart de MySQL puede tardar: se le da el mismo margen que a
            // un apagado ordenado.
            if (!p.waitFor(TIMEOUT_APAGADO_SEG * 2, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return -1;
            }
            return p.exitValue();
        } catch (IOException e) {
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    // ==================================================================
    // Una pasada de supervision sobre un servicio
    // ==================================================================
    static void pasada(Servicio s, boolean conAuth) {
        Estado e = ESTADOS.get(s.nombre());

        // Detenido a proposito: se lo deja en paz. Si todavia esta vivo se lo
        // baja una vez, para que la marca valga tambien cuando se la pone con el
        // servicio arriba.
        if (detenidoAProposito(s.nombre())) {
            if (e.handle != null && e.handle.isAlive() && e.pedidoDetenerEn == 0) {
                registrar(s.nombre(), "bajando-a-proposito",
                        "se lo marco como detenido a proposito. Se lo baja y no se lo vuelve a levantar");
                e.handle.destroy();
                e.pedidoDetenerEn = ahora();
                return;
            }
            if (e.pedidoDetenerEn != 0 && e.handle != null && e.handle.isAlive()) {
                if (transcurrido(e.pedidoDetenerEn) >= TIMEOUT_APAGADO_SEG) {
                    e.handle.destroyForcibly();
                }
                return;
            }
            registrar(s.nombre(), "detenido-a-proposito",
                    "detenido a proposito. No se reinicia hasta que se lo levante");
            e.handle = null;
            e.pedidoDetenerEn = 0;
            e.fallosLiveness = 0;
            // El cortacircuitos se limpia: volver a levantarlo a mano es
            // justamente la intervencion manual que lo rearma.
            e.agotado = false;
            e.arranques.clear();
            e.reiniciarNoAntesDe = 0;
            return;
        }

        if (e.agotado) {
            // El cortacircuitos ya actuo. No se vuelve a intentar: hace falta
            // una intervencion manual, que es justamente el punto.
            return;
        }

        // Apagado en curso. Se vigila entre pasadas en vez de esperar acá
        // mismo: bloquear el lazo hasta que un proceso termine dejaría a los
        // otros cuatro sin supervisar durante ese rato.
        if (e.pedidoDetenerEn != 0) {
            if (e.handle != null && e.handle.isAlive()) {
                if (transcurrido(e.pedidoDetenerEn) >= TIMEOUT_APAGADO_SEG) {
                    registrar(s.nombre(), "forzado",
                            "no termino en " + TIMEOUT_APAGADO_SEG + "s: se fuerza el cierre");
                    e.handle.destroyForcibly();
                }
                return;
            }
            e.pedidoDetenerEn = 0;
            e.handle = null;
            e.reiniciarNoAntesDe = ahora() + ESPERA_REINICIO_SEG;
            return;
        }

        boolean vivo = e.handle != null && e.handle.isAlive();

        if (!vivo) {
            // Separacion entre reinicios: no se vuelve a arrancar en el mismo
            // instante en que se detecta la caida. Da margen a que una
            // dependencia transitoria vuelva y evita el bucle cerrado.
            if (e.reiniciarNoAntesDe == 0) {
                e.reiniciarNoAntesDe = ahora() + ESPERA_REINICIO_SEG;
                registrar(s.nombre(), "caido",
                        "el proceso no esta vivo. Reinicia en " + ESPERA_REINICIO_SEG + "s");
                return;
            }
            if (ahora() < e.reiniciarNoAntesDe) {
                return;
            }
            intentarArranque(s, conAuth);
            return;
        }

        if (transcurrido(e.arrancadoEn) < GRACIA_SEG) {
            return;
        }

        // liveness: si falla, el proceso esta ahi pero no atiende. Es el caso
        // que un supervisor de procesos no puede ver por si solo.
        if (!sondear(s.puerto(), "liveness")) {
            e.fallosLiveness++;
            if (e.fallosLiveness < UMBRAL_FALLOS) {
                registrar(s.nombre(), "observacion-" + e.fallosLiveness,
                        "liveness no responde (" + e.fallosLiveness + "/" + UMBRAL_FALLOS
                                + "). En observacion, todavia no se reinicia");
                return;
            }
            registrar(s.nombre(), "colgado",
                    "liveness no responde en " + UMBRAL_FALLOS + " pasadas seguidas. Reiniciando");
            reiniciar(s);
            return;
        }

        if (e.fallosLiveness > 0) {
            e.fallosLiveness = 0;
        }

        // readiness: si falla con liveness en pie, lo que falta es una
        // dependencia. Reiniciar no levanta una base apagada, asi que se avisa
        // y no se toca el proceso.
        if (!sondear(s.puerto(), "readiness")) {
            registrar(s.nombre(), "degradado",
                    "liveness responde pero readiness no (dependencia caida). Se avisa, NO se reinicia");
        } else {
            registrar(s.nombre(), "en-servicio", "liveness y readiness responden");
        }
    }

    // ==================================================================
    // Arranque, reinicio y cortacircuitos
    // ==================================================================

    /** Si el pidfile apunta a un proceso vivo lo adopta; si no, lo arranca. */
    /**
     * Marcador de "detenido a proposito". Lo escribe el lanzador cuando alguien
     * baja un servicio deliberadamente, y lo borra cuando lo vuelve a levantar.
     *
     * Hace falta distinguir dos intenciones que se ven iguales desde aca: tirar
     * un servicio para ver si la supervision lo recupera —y entonces hay que
     * levantarlo—, y bajarlo porque no se lo quiere corriendo —y entonces
     * levantarlo seria pelearle a quien lo bajo. Sin esta marca, lo segundo es
     * imposible mientras el supervisor este vivo.
     */
    static Path marcaDetenido(String nombre) {
        return DIR_PIDS.resolve(nombre + ".detenido");
    }

    static boolean detenidoAProposito(String nombre) {
        return Files.isRegularFile(marcaDetenido(nombre));
    }

    static void adoptarOArrancar(Servicio s, boolean conAuth) {
        if (detenidoAProposito(s.nombre())) {
            System.out.printf("  %-24s detenido a proposito: no se arranca%n", s.nombre());
            registrar(s.nombre(), "detenido-a-proposito",
                    "detenido a proposito (hay marca en " + marcaDetenido(s.nombre()).getFileName()
                            + "). No se arranca hasta que se lo levante");
            return;
        }
        Estado e = ESTADOS.get(s.nombre());
        Optional<ProcessHandle> existente = procesoDelPidfile(s.nombre());
        if (existente.isPresent()) {
            e.handle = existente.get();
            e.arrancadoEn = ahora();
            System.out.printf("  %-24s adoptado (PID %d, puerto %d)%n",
                    s.nombre(), e.handle.pid(), s.puerto());
            registrar(s.nombre(), "adoptado", "ya estaba corriendo, PID " + e.handle.pid());
            return;
        }
        if (puertoOcupado(s.puerto())) {
            System.out.printf("  %-24s el puerto %d esta ocupado por otro proceso: no se arranca%n",
                    s.nombre(), s.puerto());
            registrar(s.nombre(), "puerto-ocupado",
                    "el puerto " + s.puerto() + " ya esta en uso y no hay pidfile: no se supervisa");
            e.agotado = true;
            return;
        }
        intentarArranque(s, conAuth);
    }

    static void intentarArranque(Servicio s, boolean conAuth) {
        Estado e = ESTADOS.get(s.nombre());

        // Cortacircuitos: se cuentan los arranques dentro de la ventana.
        long limite = ahora() - VENTANA_TOPE_SEG;
        while (!e.arranques.isEmpty() && e.arranques.peekFirst() < limite) {
            e.arranques.pollFirst();
        }
        if (e.arranques.size() >= TOPE_ARRANQUES) {
            e.agotado = true;
            registrar(s.nombre(), "agotado",
                    "agoto el tope de " + TOPE_ARRANQUES + " arranques en " + VENTANA_TOPE_SEG
                            + "s y NO se reinicia automaticamente. Hace falta revisarlo a mano");
            return;
        }

        Path jar = buscarJar(s.nombre());
        if (jar == null) {
            registrar(s.nombre(), "sin-jar",
                    "no hay jar en " + s.nombre() + "/target. Compilar con: mvn -q -DskipTests package");
            e.agotado = true;
            return;
        }

        try {
            Map<String, String> entorno = entorno(s, conAuth);
            Path log = DIR_LOGS.resolve(s.nombre() + ".log");
            ProcessBuilder pb = new ProcessBuilder(
                    rutaJava(), "-jar", jar.toString(), "--server.port=" + s.puerto());
            pb.directory(RAIZ.toFile());
            pb.environment().clear();
            pb.environment().putAll(entorno);
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));

            Process proceso = pb.start();
            e.handle = proceso.toHandle();
            e.arrancadoEn = ahora();
            e.fallosLiveness = 0;
            e.reiniciarNoAntesDe = 0;
            e.arranques.addLast(ahora());
            Files.writeString(DIR_PIDS.resolve(s.nombre() + ".pid"), String.valueOf(proceso.pid()));

            System.out.printf("  %-24s iniciado (PID %d, puerto %d)%n", s.nombre(), proceso.pid(), s.puerto());
            registrar(s.nombre(), "arrancado",
                    "iniciado con PID " + proceso.pid() + " en el puerto " + s.puerto()
                            + " (arranque " + e.arranques.size() + "/" + TOPE_ARRANQUES + " de la ventana)");
        } catch (IOException ex) {
            registrar(s.nombre(), "error-arranque", "no se pudo arrancar: " + ex.getMessage());
        }
    }

    /**
     * Le pide al proceso que termine y vuelve enseguida. El arranque lo hace
     * una pasada posterior, cuando el proceso ya murio: asi el reinicio por
     * proceso colgado y el reinicio por proceso muerto recorren el mismo
     * camino, con la misma separacion y el mismo cortacircuitos, y ninguna
     * pasada queda bloqueada esperando un apagado.
     */
    static void reiniciar(Servicio s) {
        Estado e = ESTADOS.get(s.nombre());
        e.fallosLiveness = 0;
        if (e.handle == null || !e.handle.isAlive()) {
            e.handle = null;
            e.reiniciarNoAntesDe = ahora() + ESPERA_REINICIO_SEG;
            return;
        }
        e.handle.destroy();
        e.pedidoDetenerEn = ahora();
    }

    // ==================================================================
    // Entorno del proceso hijo
    // ==================================================================
    static Map<String, String> entorno(Servicio s, boolean conAuth) {
        Map<String, String> env = new LinkedHashMap<>(System.getenv());
        env.putAll(leerEnv(RAIZ.resolve(s.nombre()).resolve(".env")));

        if (conAuth) {
            env.putAll(leerEnv(ENV_KEYCLOAK));
            env.putIfAbsent("SEGURIDAD_HABILITADA", "true");
            String origen = SECRETO_DE.get(s.nombre());
            String secreto = origen == null ? null : env.get(origen);
            if (secreto != null && !secreto.isBlank()) {
                env.put("KEYCLOAK_CLIENT_SECRET", secreto);
            } else {
                env.remove("KEYCLOAK_CLIENT_SECRET");
            }
        } else {
            env.put("SEGURIDAD_HABILITADA", "false");
            env.remove("KEYCLOAK_CLIENT_SECRET");
        }

        PROHIBIDAS.forEach(env::remove);

        // Logs JSON que lee Alloy para mandarlos a Loki. Tiene que estar aca y no
        // solo en los lanzadores: el supervisor es el que arranca los servicios en
        // el uso normal, asi que sin esto Loki se quedaria vacio justamente en el
        // camino habitual. Misma ruta que prepare_service_env de run-servicios.sh.
        try {
            Files.createDirectories(DIR_LOGS_SERVICIOS);
            env.put("DONATRACK_LOG_FILE",
                    "observabilidad/.runtime/logs/" + s.nombre() + ".log");
        } catch (IOException e) {
            // Sin directorio de logs el servicio arranca igual; lo que se pierde
            // es el envio a Loki, no el servicio.
            System.out.printf("  %-24s aviso: no se pudo preparar %s (%s)%n",
                    s.nombre(), DIR_LOGS_SERVICIOS, e.getMessage());
        }

        // Guarda del invariante: si alguna credencial prohibida sobrevivio, no
        // se arranca. Preferible un servicio caido y avisado a uno corriendo
        // con credenciales de administrador en su entorno.
        List<String> fugadas = new ArrayList<>();
        for (String prohibida : PROHIBIDAS) {
            if (env.containsKey(prohibida)) {
                fugadas.add(prohibida);
            }
        }
        if (!fugadas.isEmpty()) {
            throw new IllegalStateException(
                    "no se arranca " + s.nombre() + ": quedaron credenciales que no debe recibir: " + fugadas);
        }
        return env;
    }

    /**
     * Lee KEY=VALUE sin interpretar el contenido como codigo. Acepta comillas y
     * finales de linea de Windows, para que el mismo .env sirva en los dos
     * sistemas.
     */
    static Map<String, String> leerEnv(Path archivo) {
        Map<String, String> valores = new LinkedHashMap<>();
        if (!Files.isRegularFile(archivo)) {
            return valores;
        }
        Pattern asignacion = Pattern.compile("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=(.*)$");
        try {
            for (String linea : Files.readAllLines(archivo, StandardCharsets.UTF_8)) {
                String limpia = linea.endsWith("\r") ? linea.substring(0, linea.length() - 1) : linea;
                if (limpia.isBlank() || limpia.stripLeading().startsWith("#")) {
                    continue;
                }
                Matcher m = asignacion.matcher(limpia);
                if (!m.matches()) {
                    continue;
                }
                String valor = m.group(2);
                if (valor.length() >= 2
                        && ((valor.startsWith("\"") && valor.endsWith("\""))
                            || (valor.startsWith("'") && valor.endsWith("'")))) {
                    valor = valor.substring(1, valor.length() - 1);
                }
                valores.put(m.group(1), valor);
            }
        } catch (IOException e) {
            System.err.println("No se pudo leer " + archivo + ": " + e.getMessage());
        }
        return valores;
    }

    // ==================================================================
    // Sondeos y utilidades
    // ==================================================================
    static boolean sondear(int puerto, String sonda) {
        HttpRequest pedido = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + puerto + "/actuator/health/" + sonda))
                .timeout(Duration.ofSeconds(TIMEOUT_SONDA_SEG))
                .GET()
                .build();
        try {
            HttpResponse<Void> r = HTTP.send(pedido, HttpResponse.BodyHandlers.discarding());
            return r.statusCode() == 200;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    static boolean puertoOcupado(int puerto) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", puerto), 800);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    static Optional<ProcessHandle> procesoDelPidfile(String nombre) {
        Path pidfile = DIR_PIDS.resolve(nombre + ".pid");
        if (!Files.isRegularFile(pidfile)) {
            return Optional.empty();
        }
        try {
            long pid = Long.parseLong(Files.readString(pidfile).trim());
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
        } catch (IOException | NumberFormatException e) {
            return Optional.empty();
        }
    }

    static boolean otroSupervisorVivo() {
        if (!Files.isRegularFile(PID_SUPERVISOR)) {
            return false;
        }
        try {
            long pid = Long.parseLong(Files.readString(PID_SUPERVISOR).trim());
            return pid != ProcessHandle.current().pid()
                    && ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
        } catch (IOException | NumberFormatException e) {
            return false;
        }
    }

    static Path buscarJar(String nombre) {
        Path target = RAIZ.resolve(nombre).resolve("target");
        if (!Files.isDirectory(target)) {
            return null;
        }
        try (var archivos = Files.list(target)) {
            return archivos
                    .filter(p -> {
                        String n = p.getFileName().toString();
                        return n.endsWith(".jar") && !n.endsWith("-sources.jar");
                    })
                    .sorted()
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** El mismo Java con el que corre el supervisor, para no depender del PATH. */
    static String rutaJava() {
        String ejecutable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
                ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", ejecutable).toString();
    }

    static void detener(String nombre, ProcessHandle handle) {
        if (handle == null || !handle.isAlive()) {
            return;
        }
        handle.destroy();
        long hasta = ahora() + TIMEOUT_APAGADO_SEG;
        while (handle.isAlive() && ahora() < hasta) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (handle.isAlive()) {
            registrar(nombre, "forzado", "no termino en " + TIMEOUT_APAGADO_SEG + "s: se fuerza el cierre");
            handle.destroyForcibly();
        }
    }

    static void apagar() {
        corriendo = false;
        System.out.println();
        System.out.println("Parando los servicios...");
        for (Servicio s : SERVICIOS) {
            Estado e = ESTADOS.get(s.nombre());
            if (e == null || e.handle == null) {
                continue;
            }
            detener(s.nombre(), e.handle);
            try {
                Files.deleteIfExists(DIR_PIDS.resolve(s.nombre() + ".pid"));
            } catch (IOException ignored) {
                // El pidfile sobrante no impide nada: el proximo arranque lo
                // valida contra el proceso antes de confiar en el.
            }
            System.out.println("  " + s.nombre() + " detenido");
        }
        try {
            Files.deleteIfExists(PID_SUPERVISOR);
        } catch (IOException ignored) {
            // Idem.
        }
    }

    static void informar() {
        boolean supervisado = otroSupervisorVivo();
        System.out.println("Supervisor: " + (supervisado ? "corriendo" : "no esta corriendo"));
        System.out.println();
        for (Servicio s : SERVICIOS) {
            Optional<ProcessHandle> h = procesoDelPidfile(s.nombre());
            String estado = h.isPresent() ? "PID " + h.get().pid()
                    : detenidoAProposito(s.nombre()) ? "detenido a proposito"
                    : puertoOcupado(s.puerto()) ? "puerto en uso" : "parado";
            String liveness = h.isPresent() || puertoOcupado(s.puerto())
                    ? (sondear(s.puerto(), "liveness") ? "UP" : "sin respuesta") : "-";
            String readiness = h.isPresent() || puertoOcupado(s.puerto())
                    ? (sondear(s.puerto(), "readiness") ? "UP" : "sin respuesta") : "-";
            System.out.printf("  %-24s puerto %d  %-16s liveness=%-12s readiness=%s%n",
                    s.nombre(), s.puerto(), estado, liveness, readiness);
        }
        if (!SUPERVISAR_CONTENEDORES) {
            return;
        }
        if (!hayDocker()) {
            System.out.println();
            System.out.println("  Sin docker en el PATH: los contenedores no se supervisan.");
            return;
        }
        System.out.println();
        for (String c : CONTENEDORES) {
            System.out.printf("  %-24s %s%n", c, switch (saludContenedor(c)) {
                case AUSENTE -> "no existe";
                case PARADO -> "parado";
                case ARRANCANDO -> "arrancando (healthcheck en starting)";
                case SANO -> "sano";
                case ENFERMO -> "UNHEALTHY -- se reinicia tras " + UMBRAL_FALLOS + " pasadas";
                case SIN_SONDA -> "corriendo, sin healthcheck";
            });
        }
    }

    /**
     * Escribe una linea en la bitacora solo cuando el estado cambia. Una linea
     * por pasada daria miles de lineas iguales por dia y haria ilegible lo que
     * de verdad paso.
     */
    static void registrar(String quien, String evento, String detalle) {
        if (evento.equals(ULTIMO_EVENTO.get(quien))) {
            return;
        }
        ULTIMO_EVENTO.put(quien, evento);
        String linea = LocalDateTime.now().format(RELOJ) + " [" + quien + "] " + detalle;
        System.out.println(linea);
        try {
            Files.writeString(BITACORA, linea + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            System.err.println("No se pudo escribir la bitacora: " + ex.getMessage());
        }
    }

    static long ahora() {
        return System.currentTimeMillis() / 1000L;
    }

    static long transcurrido(long desde) {
        return ahora() - desde;
    }

    /**
     * Lista separada por comas tomada del entorno, con la de por defecto como
     * respaldo. Hace falta porque los nombres no son los mismos en todas las
     * instalaciones: en el servidor la base de Logistica es un servicio
     * administrado y no un contenedor, por ejemplo.
     */
    static List<String> lista(String variable, String... porDefecto) {
        String v = System.getenv(variable);
        if (v == null || v.isBlank()) {
            return List.of(porDefecto);
        }
        List<String> valores = new ArrayList<>();
        for (String parte : v.split(",")) {
            String limpio = parte.trim();
            if (!limpio.isEmpty()) {
                valores.add(limpio);
            }
        }
        return List.copyOf(valores);
    }

    static long entero(String variable, long porDefecto) {
        String v = System.getenv(variable);
        if (v == null || v.isBlank()) {
            return porDefecto;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return porDefecto;
        }
    }

    private Supervisor() { }
}
