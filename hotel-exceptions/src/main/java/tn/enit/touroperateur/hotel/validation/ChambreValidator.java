package tn.enit.touroperateur.hotel.validation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.CapaciteInsuffisanteException;
import tn.enit.touroperateur.hotel.exception.ChambreTypeAlreadyExistsException;
import tn.enit.touroperateur.hotel.exception.ChambresIndisponiblesException;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

/** Business rules of the hotel service (doc 03, section 7.2). */
@Component
@RequiredArgsConstructor
public class ChambreValidator {

    private final ChambreRepository repository;

    public void assertTypeUnique(String type) {
        if (repository.existsByType(type)) {
            throw new ChambreTypeAlreadyExistsException(type);
        }
    }

    public void assertTypeUniqueForUpdate(Long id, String type) {
        if (repository.existsByTypeAndIdNot(type, id)) {
            throw new ChambreTypeAlreadyExistsException(type);
        }
    }

    public void assertDisponibilite(Chambre c, int nombreChambres) {
        if (c.getNombreDisponible() < nombreChambres) {
            throw new ChambresIndisponiblesException(c.getId(), c.getType(), nombreChambres, c.getNombreDisponible());
        }
    }

    public void assertCapacite(Chambre c, int nombreChambres, Integer nombrePersonnes) {
        if (nombrePersonnes != null && c.getCapacite() * nombreChambres < nombrePersonnes) {
            throw new CapaciteInsuffisanteException(c.getId(), c.getCapacite(), nombreChambres, nombrePersonnes);
        }
    }
}
