package tn.enit.touroperateur.hotel.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.ChambreNotFoundException;
import tn.enit.touroperateur.hotel.idempotence.Idempotence;
import tn.enit.touroperateur.hotel.mapper.ChambreMapper;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;
import tn.enit.touroperateur.hotel.service.ChambreService;
import tn.enit.touroperateur.hotel.validation.ChambreValidator;

import java.math.BigDecimal;
import java.util.List;

@Service
public class ChambreServiceImpl implements ChambreService {

    private final ChambreRepository repository;
    private final ChambreMapper mapper;
    private final ChambreValidator validator;
    private final Idempotence idempotence;

    public ChambreServiceImpl(ChambreRepository repository, ChambreMapper mapper, ChambreValidator validator,
                              Idempotence idempotence) {
        this.repository = repository;
        this.mapper = mapper;
        this.validator = validator;
        this.idempotence = idempotence;
    }

    @Override
    @Transactional
    public ChambreResponse create(ChambreRequest req) {
        validator.assertTypeUnique(req.type());
        Chambre chambre = mapper.toEntity(req);
        return mapper.toResponse(repository.save(chambre));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChambreResponse> findAll(Integer capaciteMin) {
        List<Chambre> chambres;
        if (capaciteMin == null) {
            chambres = repository.findAll();
        } else {
            chambres = repository.findByCapaciteGreaterThanEqual(capaciteMin);
        }
        return chambres.stream().map(mapper::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ChambreResponse findById(Long id) {
        return mapper.toResponse(findChambre(id));
    }

    @Override
    @Transactional
    public ChambreResponse update(Long id, ChambreRequest req) {
        Chambre chambre = findChambre(id);
        validator.assertTypeUniqueForUpdate(id, req.type());
        mapper.updateEntity(chambre, req);
        return mapper.toResponse(repository.save(chambre));
    }

    @Override
    @Transactional
    public void delete(Long id) {
        Chambre chambre = findChambre(id);
        repository.delete(chambre);
    }

    @Override
    @Transactional(readOnly = true)
    public DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes) {
        Chambre chambre = findChambre(id);

        boolean assezDeChambres = chambre.getNombreDisponible() >= nombreChambres;
        boolean assezDePlaces = nombrePersonnes == null
                || chambre.getCapacite() * nombreChambres >= nombrePersonnes;
        BigDecimal prixTotal = chambre.getPrix().multiply(BigDecimal.valueOf(nombreChambres));

        return new DisponibiliteResponse(
                chambre.getId(),
                chambre.getType(),
                nombreChambres,
                chambre.getNombreDisponible(),
                assezDeChambres,
                assezDePlaces,
                prixTotal);
    }

    @Override
    @Transactional
    public ChambreResponse reserver(Long id, ReservationChambreRequest req, String cle) {
        int nombreChambres = req.nombreChambres();
        String operation = "reserver:" + id + ":" + nombreChambres;
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Chambre chambre = findChambre(id);
        if (dejaTraitee) {
            return mapper.toResponse(chambre);
        }

        // order fixed by doc 03: 404 (above) → 422 stock → 422 capacity
        validator.assertDisponibilite(chambre, nombreChambres);
        validator.assertCapacite(chambre, nombreChambres, req.nombrePersonnes());

        chambre.retirerChambres(nombreChambres);
        idempotence.enregistrer(cle, operation);
        return mapper.toResponse(repository.saveAndFlush(chambre));
    }

    @Override
    @Transactional
    public ChambreResponse liberer(Long id, LiberationChambreRequest req, String cle) {
        String operation = "liberer:" + id + ":" + req.nombreChambres();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Chambre chambre = findChambre(id);
        if (dejaTraitee) {
            return mapper.toResponse(chambre);
        }
        chambre.ajouterChambres(req.nombreChambres());
        idempotence.enregistrer(cle, operation);
        return mapper.toResponse(repository.saveAndFlush(chambre));
    }

    /** The only place that loads a {@link Chambre}: an unknown id always ends in a 404. */
    private Chambre findChambre(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ChambreNotFoundException(id));
    }
}
