package tn.enit.touroperateur.hotel.mapper;

import org.springframework.stereotype.Component;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.entity.Chambre;

@Component
public class ChambreMapper {

    public Chambre toEntity(ChambreRequest r) {
        Chambre c = new Chambre();
        updateEntity(c, r);
        return c;
    }

    public void updateEntity(Chambre target, ChambreRequest r) {
        target.setType(r.type());
        target.setCapacite(r.capacite());
        target.setNombreDisponible(r.nombreDisponible());
        target.setPrix(r.prix());
    }

    public ChambreResponse toResponse(Chambre c) {
        return new ChambreResponse(c.getId(), c.getType(), c.getCapacite(), c.getNombreDisponible(), c.getPrix());
    }
}
