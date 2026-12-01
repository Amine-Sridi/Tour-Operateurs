package tn.enit.touroperateur.hotel.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.hotel.dto.ChambreRequest;
import tn.enit.touroperateur.hotel.dto.ChambreResponse;
import tn.enit.touroperateur.hotel.dto.DisponibiliteResponse;
import tn.enit.touroperateur.hotel.dto.LiberationChambreRequest;
import tn.enit.touroperateur.hotel.dto.ReservationChambreRequest;
import tn.enit.touroperateur.hotel.entity.Chambre;
import tn.enit.touroperateur.hotel.exception.ChambreNotFoundException;
import tn.enit.touroperateur.hotel.mapper.ChambreMapper;
import tn.enit.touroperateur.hotel.repository.ChambreRepository;
import tn.enit.touroperateur.hotel.service.ChambreService;
import tn.enit.touroperateur.hotel.validation.ChambreValidator;

import java.math.BigDecimal;
import java.util.List;

/** Nominal behaviour (doc 02) + business-rule checks and errors (doc 03). */
@Service
@RequiredArgsConstructor
public class ChambreServiceImpl implements ChambreService {

    private final ChambreRepository repository;
    private final ChambreMapper mapper;
    private final ChambreValidator validator;

    // UC-H1
    @Override
    @Transactional
    public ChambreResponse create(ChambreRequest req) {
        validator.assertTypeUnique(req.type());
        Chambre saved = repository.save(mapper.toEntity(req));
        return mapper.toResponse(saved);
    }

    // UC-H2
    @Override
    @Transactional(readOnly = true)
    public List<ChambreResponse> findAll(Integer capaciteMin) {
        List<Chambre> chambres = capaciteMin == null
                ? repository.findAll()
                : repository.findByCapaciteGreaterThanEqual(capaciteMin);
        return chambres.stream().map(mapper::toResponse).toList();
    }

    // UC-H3
    @Override
    @Transactional(readOnly = true)
    public ChambreResponse findById(Long id) {
        return mapper.toResponse(findChambre(id));
    }

    // UC-H4
    @Override
    @Transactional
    public ChambreResponse update(Long id, ChambreRequest req) {
        Chambre c = findChambre(id);
        validator.assertTypeUniqueForUpdate(id, req.type());
        mapper.updateEntity(c, req);
        return mapper.toResponse(repository.save(c));
    }

    // UC-H5
    @Override
    @Transactional
    public void delete(Long id) {
        repository.delete(findChambre(id));
    }

    // UC-H6 (no change to data)
    @Override
    @Transactional(readOnly = true)
    public DisponibiliteResponse verifierDisponibilite(Long id, int nombreChambres, Integer nombrePersonnes) {
        Chambre c = findChambre(id);
        boolean disponible = c.getNombreDisponible() >= nombreChambres;
        boolean capaciteSuffisante = nombrePersonnes == null
                || c.getCapacite() * nombreChambres >= nombrePersonnes;
        BigDecimal prixTotal = c.getPrix().multiply(BigDecimal.valueOf(nombreChambres));
        return new DisponibiliteResponse(c.getId(), c.getType(), nombreChambres, c.getNombreDisponible(),
                disponible, capaciteSuffisante, prixTotal);
    }

    // UC-H7
    @Override
    @Transactional
    public ChambreResponse reserver(Long id, ReservationChambreRequest req) {
        Chambre c = findChambre(id);
        validator.assertDisponibilite(c, req.nombreChambres());
        validator.assertCapacite(c, req.nombreChambres(), req.nombrePersonnes());
        c.setNombreDisponible(c.getNombreDisponible() - req.nombreChambres());
        return mapper.toResponse(repository.save(c));
    }

    // UC-H8
    @Override
    @Transactional
    public ChambreResponse liberer(Long id, LiberationChambreRequest req) {
        Chambre c = findChambre(id);
        c.setNombreDisponible(c.getNombreDisponible() + req.nombreChambres());
        return mapper.toResponse(repository.save(c));
    }

    // single lookup point
    private Chambre findChambre(Long id) {
        return repository.findById(id).orElseThrow(() -> new ChambreNotFoundException(id));
    }
}
