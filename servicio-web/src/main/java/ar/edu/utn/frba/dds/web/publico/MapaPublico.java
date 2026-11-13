package ar.edu.utn.frba.dds.web.publico;

import ar.edu.utn.frba.dds.web.mapa.MarcadoresMapa;

/**
 * Datos del mapa público de donaciones entregadas (requerimiento mínimo de UI n°2).
 * {@link MapaPublicoApis} es la implementación real; {@link MapaPublicoEjemplo} la
 * reemplaza en el perfil dev con datos inventados.
 */
public interface MapaPublico {

    MarcadoresMapa entregasRealizadas();
}
