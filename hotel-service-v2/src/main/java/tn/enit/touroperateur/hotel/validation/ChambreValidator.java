package tn.enit.touroperateur.hotel.validation;

import org.springframework.stereotype.Component;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.CapaciteInsuffisanteException;
import tn.enit.touroperateur.hotel.exception.ChambreTypeAlreadyExistsException;
import tn.enit.touroperateur.hotel.exception.ChambresIndisponiblesException;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;

/** Business rules of the hotel service. Each method returns normally or throws a {@code BusinessException}. */
@Component
public class ChambreValidator {

    private final ChambreRepository repository;

    public ChambreValidator(ChambreRepository repository) {
        this.repository = repository;
    }

    /** Create: the type must not exist yet. */
    public void assertTypeUnique(String type) {
        if (repository.existsByType(type)) {
            throw new ChambreTypeAlreadyExistsException(type);
        }
    }

    /** Update: the type must not belong to another row (keeping its own type is fine). */
    public void assertTypeUniqueForUpdate(Long id, String type) {
        if (repository.existsByTypeAndIdNot(type, id)) {
            throw new ChambreTypeAlreadyExistsException(type);
        }
    }

    /** Reserve: enough free rooms. */
    public void assertDisponibilite(Chambre c, int nombreChambres) {
        int disponibles = c.getNombreDisponible();
        if (nombreChambres > disponibles) {
            throw new ChambresIndisponiblesException(c.getId(), c.getType(), nombreChambres, disponibles);
        }
    }

    /** Reserve: when a number of people is given, the rooms must hold them all. */
    public void assertCapacite(Chambre c, int nombreChambres, Integer nombrePersonnes) {
        if (nombrePersonnes == null) {
            return;
        }
        int places = c.getCapacite() * nombreChambres;
        if (places < nombrePersonnes) {
            throw new CapaciteInsuffisanteException(c.getId(), c.getCapacite(), nombreChambres, nombrePersonnes);
        }
    }
}
