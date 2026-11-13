package ar.edu.utn.frba.dds.donaciones.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class DireccionDTO {
    private String calle;
    private String numero;
    private CiudadDTO ciudad;
    // Solo se usan en la sede de una entidad beneficiaria (D-042): la dirección de un
    // donante humano nunca las completa. Null si la sede no se marcó en el mapa.
    private Double latitud;
    private Double longitud;
}
