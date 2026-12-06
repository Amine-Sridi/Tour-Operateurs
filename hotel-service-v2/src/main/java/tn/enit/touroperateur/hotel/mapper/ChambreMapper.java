package tn.enit.touroperateur.hotel.mapper;

import org.springframework.stereotype.Component;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.entity.Chambre;

/** Converts between the API records and the {@link Chambre} entity. */
@Component
public class ChambreMapper {

    public Chambre toEntity(ChambreRequest r) {
        return new Chambre(r.type(), r.capacite(), r.nombreDisponible(), r.prix());
    }

    /** Copies every field of the request onto an existing entity (id and version are kept). */
    public void updateEntity(Chambre target, ChambreRequest r) {
        target.setType(r.type());
        target.setCapacite(r.capacite());
        target.setNombreDisponible(r.nombreDisponible());
        target.setPrix(r.prix());
    }

    public ChambreResponse toResponse(Chambre c) {
        return new ChambreResponse(
                c.getId(),
                c.getType(),
                c.getCapacite(),
                c.getNombreDisponible(),
                c.getPrix());
    }
}
