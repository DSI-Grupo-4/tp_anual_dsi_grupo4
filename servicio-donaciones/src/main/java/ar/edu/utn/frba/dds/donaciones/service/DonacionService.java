package ar.edu.utn.frba.dds.donaciones.service;

import ar.edu.utn.frba.dds.donaciones.domain.donaciones.CambioEstado;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.Donacion;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EstadoTrack;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.GestorDonaciones;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.ItemDonado;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.SolicitudDonacion;
import ar.edu.utn.frba.dds.donaciones.domain.lugares.Direccion;
import ar.edu.utn.frba.dds.donaciones.domain.personas.Donante;
import ar.edu.utn.frba.dds.donaciones.domain.personas.EntidadBeneficiaria;
import ar.edu.utn.frba.dds.donaciones.domain.personas.GestorDonantes;
import ar.edu.utn.frba.dds.donaciones.client.IncentivosClient;
import ar.edu.utn.frba.dds.donaciones.domain.donaciones.EventoAplicado;
import ar.edu.utn.frba.dds.donaciones.integracion.PublicadorEventosPort;
import ar.edu.utn.frba.dds.donaciones.repository.EventoAplicadoRepository;
import ar.edu.utn.frba.dds.donaciones.repository.ItemDonadoRepository;
import ar.edu.utn.frba.dds.donaciones.repository.NecesidadRepository;
import ar.edu.utn.frba.dds.donaciones.dto.CambioEstadoDTO;
import ar.edu.utn.frba.dds.donaciones.dto.CargaDonacionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.CiudadDTO;
import ar.edu.utn.frba.dds.donaciones.dto.DireccionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionDTO;
import ar.edu.utn.frba.dds.donaciones.dto.DonacionPendienteDTO;
import ar.edu.utn.frba.dds.donaciones.dto.ItemDonadoDTO;
import ar.edu.utn.frba.dds.donaciones.dto.ProvinciaDTO;
import ar.edu.utn.frba.dds.donaciones.dto.TimeStampDTO;
import org.springframework.stereotype.Service;

import java.util.List;
import ar.edu.utn.frba.dds.donaciones.domain.categorias.*;
import ar.edu.utn.frba.dds.donaciones.dto.ActualizarDonacionDTO;

@Service
public class DonacionService {

    private final GestorDonaciones gestorDonaciones;
    private final GestorDonantes gestorDonantes;
    private final PublicadorEventosPort publicadorEventos;
    private final IncentivosClient incentivosClient;
    private final EventoAplicadoRepository eventoAplicadoRepository;
    private final NecesidadRepository necesidadRepository;
    private final ItemDonadoRepository itemDonadoRepository;

    public DonacionService(GestorDonaciones gestorDonaciones, GestorDonantes gestorDonantes,
                            PublicadorEventosPort publicadorEventos, IncentivosClient incentivosClient,
                            EventoAplicadoRepository eventoAplicadoRepository, NecesidadRepository necesidadRepository,
                            ItemDonadoRepository itemDonadoRepository) {
        this.gestorDonaciones = gestorDonaciones;
        this.gestorDonantes = gestorDonantes;
        this.publicadorEventos = publicadorEventos;
        this.incentivosClient = incentivosClient;
        this.eventoAplicadoRepository = eventoAplicadoRepository;
        this.necesidadRepository = necesidadRepository;
        this.itemDonadoRepository = itemDonadoRepository;
    }

    /**
     * Carga única de bienes: arma una SolicitudDonacion con todos los ítems
     * recibidos y deja que segmentar() la parta en una Donacion por
     * subcategoría. Reemplaza el alta directa de un único ítem que había
     * antes, que ni siquiera aceptaba categoría/subcategoría.
     */
    // Transaccional: solicitud+items se persisten primero (quedan
    // administrados por la sesión), y segmentar() recién después reasigna
    // esos mismos items a las Donacion nuevas -- sin esto, la reasignación
    // de FK pasa sobre entidades transitorias y el cascade de persistencia
    // no sabe en qué orden resolverlas.
    @org.springframework.transaction.annotation.Transactional
    public List<DonacionDTO> crear(CargaDonacionDTO dto) {
        Donante donante = gestorDonantes.buscarPorId(dto.getDonanteId());
        if (!donante.isActivo()) {
            throw new IllegalStateException(
                    "No se puede registrar una donación: el donante " + donante.getId() + " está inactivo");
        }

        SolicitudDonacion solicitud = new SolicitudDonacion(dto.getDescripcion());
        solicitud.setDonante(donante);

        for (ItemDonadoDTO itemDto : dto.getItems()) {
            solicitud.agregarItem(convertirItemDominio(itemDto));
        }

        gestorDonaciones.registrarSolicitud(solicitud);
        List<Donacion> segmentadas = solicitud.segmentar();
        donante.registrarActividad();
        return segmentadas.stream()
                .map(gestorDonaciones::registrarDonacion)
                .peek(incentivosClient::registrarActividadDonacion)
                .map(this::convertirADTO)
                .toList();
    }

    private ItemDonado convertirItemDominio(ItemDonadoDTO dto) {
        if (dto == null) throw new IllegalArgumentException("El item es obligatorio");
        return new ItemDonado(null, dto.getDescripcion(), dto.getCategoria(), dto.getSubcategoria(),
                dto.getUnidadMedida(), dto.getCantidad(), dto.getFoto(),
                dto.getFechaVencimiento() == null ? null : new Perecedero(dto.getFechaVencimiento()),
                dto.getCondicion() == null ? null : new ConEstado(dto.getCondicion()),
                dto.getPesoKg(), dto.getVolumenM3(), dto.getAlturaM());
    }

    private ItemDonadoDTO convertirItemADTO(ItemDonado item) {
        ItemDonadoDTO dto = new ItemDonadoDTO();
        dto.setDescripcion(item.getDescripcion());
        dto.setCategoria(item.getCategoria());
        dto.setSubcategoria(item.getSubcategoria());
        dto.setUnidadMedida(item.getUnidadMedida());
        dto.setCantidad(item.getCantidad());
        dto.setFoto(item.getFoto());
        dto.setCondicion(item.condicion());
        dto.setFechaVencimiento(item.vencimiento());
        dto.setPesoKg(item.getPesoKg());
        dto.setVolumenM3(item.getVolumenM3());
        dto.setAlturaM(item.getAlturaM());
        return dto;
    }

    public List<DonacionDTO> obtenerTodas() {
        return gestorDonaciones.getDonaciones().stream().map(this::convertirADTO).toList();
    }

    public DonacionDTO obtenerPorId(Long id) {
        return convertirADTO(obtenerDominioPorId(id));
    }

    // Transaccional: ahora GestorDonaciones.eliminar() hace dos pasos (huérfanar
    // los items y recién después borrar la donación) que deben confirmarse juntos.
    @org.springframework.transaction.annotation.Transactional
    public void eliminar(Long id) {
        gestorDonaciones.eliminar(id);
    }

    /** Reemplazo validado y atómico del grupo; conserva identidad, origen e historial. */
    @org.springframework.transaction.annotation.Transactional
    public DonacionDTO actualizar(Long id, ActualizarDonacionDTO dto) {
        Donacion donacion = obtenerDominioPorId(id);
        List<ItemDonado> nuevos = dto.getItems().stream().map(this::convertirItemDominio).toList();
        List<ItemDonado> anteriores = donacion.getItems();
        donacion.reemplazarItems(nuevos);
        // Los items viejos quedan huérfanos (donacion = null) en vez de
        // borrarse -- ya no forman parte de donacion.items, así que el
        // cascade de Donacion no los alcanza; hay que guardarlos aparte.
        itemDonadoRepository.saveAll(anteriores);
        donacion = gestorDonaciones.guardar(donacion);
        gestorDonaciones.getDeposito().reemplazarItems(anteriores, nuevos);
        return convertirADTO(donacion);
    }

    @org.springframework.transaction.annotation.Transactional
    public synchronized DonacionDTO cambiarEstado(Long id, CambioEstadoDTO dto) {
        Donacion donacion = obtenerDominioPorId(id);
        if (dto.getEventoId() != null && eventoAplicadoRepository.existsById(dto.getEventoId())) return convertirADTO(donacion);
        boolean repetido = dto.getEventoId() != null && donacion.getEstadoActual() == dto.getNuevoEstado();
        if (!repetido) donacion.cambiarEstado(dto.getNuevoEstado(), dto.getJustificacion());

        // La necesidad se descuenta recién cuando la entrega se confirma de
        // verdad (ENTREGADA), no cuando se asigna (ver confirmarAsignacion)
        // -- "se considera satisfecha cuando SE RECIBE una cantidad de
        // bienes" (texto del enunciado). Antes se acreditaba en el momento
        // de asignar, así que una entrega que después fallaba en el
        // traslado dejaba una Necesidad acreditada con bienes que nunca
        // llegaron, sin forma de revertirlo.
        if (!repetido && dto.getNuevoEstado() == EstadoTrack.ENTREGADA && donacion.getNecesidadAsignada() != null) {
            donacion.getNecesidadAsignada().recibir(donacion.getCantidadAsignada());
            necesidadRepository.save(donacion.getNecesidadAsignada());
        }

        donacion = gestorDonaciones.guardar(donacion);
        DonacionDTO resultado = convertirADTO(donacion);
        // Se publica el dominio, no el DTO, porque RabbitPublicadorEventos
        // necesita resolver la EntidadBeneficiaria/Donante para el contacto.
        // origenEvento permite que un cambio de estado disparado por un evento
        // de Logística (ver EventosLogisticaScheduler) publique el tipoEvento
        // real en vez del genérico, sin abrir un segundo camino de publicación.
        String tipoEvento = dto.getOrigenEvento() != null ? dto.getOrigenEvento() : "CAMBIO_ESTADO_DONACION";
        publicadorEventos.publicar(tipoEvento, donacion, dto);

        // Actualiza la actividad ya registrada en el alta; donacionId evita contarla dos veces.
        if (dto.getNuevoEstado() == EstadoTrack.ENTREGADA) {
            incentivosClient.registrarActividadDonacion(donacion);
        }
        if (dto.getEventoId() != null) eventoAplicadoRepository.save(new EventoAplicado(dto.getEventoId()));
        return resultado;
    }

    /**
     * Confirma la asignación de una donación a una entidad beneficiaria
     * (resultado del matchmaking). Antes esto lo hacía MatchmakingService
     * mutando el dominio directo, sin pasar por acá — por eso el evento
     * hacia Notificaciones nunca se disparaba en este camino, a diferencia
     * de cambiarEstado(). Unificado en un solo lugar.
     *
     * La entidad elegida tiene que salir del resultado de los algoritmos
     * (GET /{id}/candidatas), no puede ser cualquiera -- si todavía no se
     * corrió matchmaking, 409; si la entidad no apareció en ninguna de las
     * 3 listas, 400. Si además la entidad tiene una necesidad pendiente de
     * la misma subcategoría/unidad, se vincula (necesidadAsignada) -- el
     * descuento real contra ella ocurre recién en cambiarEstado() cuando
     * la entrega se confirma ENTREGADA, no acá: asignar es una promesa,
     * todavía puede fallar en el traslado.
     */
    @org.springframework.transaction.annotation.Transactional
    public DonacionDTO confirmarAsignacion(Long id, EntidadBeneficiaria entidad) {
        Donacion donacion = obtenerDominioPorId(id);
        // Defensa en profundidad: el matchmaking (ver
        // EntidadBeneficiariaService.obtenerEntidadesDominio()) ya excluye
        // a las entidades inactivas de candidatasPropuestas(), pero esta
        // entidad llega acá resuelta directo por id (DonacionController.asignar),
        // no desde esa lista -- una entidad inactiva nunca puede ser el
        // destino de una asignación nueva.
        if (!entidad.isActiva()) {
            throw new IllegalStateException(
                    "La entidad " + entidad.getId() + " está inactiva y no puede recibir nuevas asignaciones");
        }
        if (donacion.getPesoKg() == null || donacion.getVolumenM3() == null || donacion.getAlturaM() == null)
            throw new IllegalArgumentException("Complete pesoKg, volumenM3 y alturaM de todos los items antes de asignar");
        if (donacion.getResultadoMatchmaking() == null)
            throw new IllegalStateException("Ejecute el matchmaking de esta donación (GET /api/donaciones/" + id + "/candidatas) antes de asignarla");
        if (!donacion.candidatasPropuestas().contains(entidad))
            throw new IllegalArgumentException("La entidad " + entidad.getId() + " no fue propuesta por los algoritmos de asignación para esta donación");

        donacion.cambiarEstado(EstadoTrack.ASIGNACION_REALIZADA, null);
        donacion.setEntidadBeneficiaria(entidad);

        entidad.necesidadesPendientes().stream()
                .filter(n -> n.getSubcategoria() == donacion.getSubcategoria()
                        && n.getUnidadMedida() == donacion.getUnidadMedida())
                .findFirst()
                .ifPresent(donacion::setNecesidadAsignada);

        Donacion donacionGuardada = gestorDonaciones.guardar(donacion);
        DonacionDTO resultado = convertirADTO(donacionGuardada);
        publicadorEventos.publicar("DONACION_ASIGNADA", donacionGuardada);
        return resultado;
    }

    public List<TimeStampDTO> obtenerHistorial(Long id) {
        return obtenerDominioPorId(id).getHistorialEstados().stream()
                .map(this::convertirCambioEstadoADTO)
                .toList();
    }

    public List<Donacion> obtenerDonacionesEnDeposito() {
        return gestorDonaciones.getDonacionesPorEstado(EstadoTrack.EN_DEPOSITO);
    }

    public List<DonacionPendienteDTO> obtenerPendientes(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page debe ser >= 0");
        }
        if (size <= 0 || size > 100) {
            throw new IllegalArgumentException("size debe estar entre 1 y 100");
        }

        // Antes traía TODAS las donaciones (findAll()) para filtrar y paginar
        // en memoria con skip/limit -- ahora la paginación la hace la base.
        org.springframework.data.domain.Pageable pageable =
                org.springframework.data.domain.PageRequest.of(page, size);
        return gestorDonaciones.getDonacionesPendientesDePlanificacion(pageable).stream()
                .map(this::convertirAPendienteDTO)
                .toList();
    }

    private DonacionPendienteDTO convertirAPendienteDTO(Donacion donacion) {
        DonacionPendienteDTO dto = new DonacionPendienteDTO();
        dto.setIdDonacion(donacion.getId().intValue());
        var entidadBeneficiaria = donacion.getEntidadBeneficiaria();
        dto.setEntidadBeneficiariaAsociadaID(entidadBeneficiaria.getId().intValue());
        DireccionDTO direccionDestino = convertirDireccionADTO(entidadBeneficiaria.getDireccion());
        if (direccionDestino != null) {
            // Coordenadas de la sede (D-042): Logística las guarda y las usa para el mapa público.
            direccionDestino.setLatitud(entidadBeneficiaria.getLatitudSede());
            direccionDestino.setLongitud(entidadBeneficiaria.getLongitudSede());
        }
        dto.setDireccionDestino(direccionDestino);

        dto.setPesoKG(donacion.getPesoKg());
        dto.setVolumenM3(donacion.getVolumenM3());
        dto.setAlturaM(donacion.getAlturaM());
        return dto;
    }

    private DireccionDTO convertirDireccionADTO(Direccion direccion) {
        if (direccion == null) {
            return null;
        }

        DireccionDTO dto = new DireccionDTO();
        dto.setCalle(direccion.getCalle());
        dto.setNumero(direccion.getNumero());

        if (direccion.getCiudad() != null) {
            CiudadDTO ciudadDTO = new CiudadDTO();
            ciudadDTO.setNombre(direccion.getCiudad().getNombre());

            if (direccion.getCiudad().getProvincia() != null) {
                ProvinciaDTO provinciaDTO = new ProvinciaDTO();
                provinciaDTO.setNombre(direccion.getCiudad().getProvincia().getNombre());
                ciudadDTO.setProvincia(provinciaDTO);
            }

            dto.setCiudad(ciudadDTO);
        }

        return dto;
    }

    public Donacion obtenerDominioPorId(Long id) {
        return gestorDonaciones.buscarPorId(id);
    }

    /** GET /{id}/candidatas corre el matchmaking a demanda y necesita persistir el resultado vigente. */
    public void registrarResultadoMatchmaking(Donacion donacion, ar.edu.utn.frba.dds.donaciones.domain.donaciones.ResultadoMatchmaking resultado) {
        donacion.setResultadoMatchmaking(resultado);
        gestorDonaciones.guardar(donacion);
    }

    public DonacionDTO convertirADTO(Donacion donacion) {
        DonacionDTO dto = new DonacionDTO();
        dto.setId(donacion.getId());
        dto.setFechaCreacion(donacion.getFechaCreacion());
        if (donacion.getDonante() != null) {
            dto.setDonanteId(donacion.getDonante().getId());
        }
        dto.setDescripcionItem(donacion.getItems().stream().map(ItemDonado::getDescripcion).collect(java.util.stream.Collectors.joining("; ")));
        dto.setItems(donacion.getItems().stream().map(this::convertirItemADTO).toList());
        dto.setCategoria(donacion.getCategoria());
        dto.setSubcategoria(donacion.getSubcategoria());
        dto.setUnidadMedida(donacion.getUnidadMedida());
        dto.setSolicitudOrigenId(donacion.getSolicitudOrigen() == null ? null : donacion.getSolicitudOrigen().getId());
        dto.setCantidadAsignada(donacion.getCantidadAsignada());
        dto.setEstadoActual(donacion.getEstadoActual());

        if (donacion.getEntidadBeneficiaria() != null) {
            dto.setEntidadBeneficiariaId(donacion.getEntidadBeneficiaria().getId());
        }
        if (donacion.getNecesidadAsignada() != null) {
            dto.setNecesidadId(donacion.getNecesidadAsignada().getId());
        }

        dto.setPesoKg(donacion.getPesoKg());
        dto.setVolumenM3(donacion.getVolumenM3());
        dto.setAlturaM(donacion.getAlturaM());

        return dto;
    }

    private TimeStampDTO convertirCambioEstadoADTO(CambioEstado cambioEstado) {
        TimeStampDTO dto = new TimeStampDTO();
        dto.setEstado(cambioEstado.getEstadoNuevo());
        dto.setFecha(cambioEstado.getFechaCambio());
        dto.setJustificacion(cambioEstado.getJustificacion());
        return dto;
    }
}
