package tn.enit.touroperateur.vols.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.DisponibiliteVolResponse;
import tn.enit.touroperateur.vols.dto.SiegesRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.entity.Vol;
import tn.enit.touroperateur.vols.exception.SiegesInsuffisantsException;
import tn.enit.touroperateur.vols.exception.VolAlreadyExistsException;
import tn.enit.touroperateur.vols.exception.VolNotFoundException;
import tn.enit.touroperateur.vols.idempotence.Idempotence;
import tn.enit.touroperateur.vols.repository.VolRepository;

import java.math.BigDecimal;
import java.util.List;

@Service
public class VolService {

    private final VolRepository repository;
    private final Idempotence idempotence;

    public VolService(VolRepository repository, Idempotence idempotence) {
        this.repository = repository;
        this.idempotence = idempotence;
    }

    @Transactional
    public VolResponse create(CreateVolRequest req) {
        if (repository.existsByNumero(req.numero())) {
            throw new VolAlreadyExistsException(req.numero());
        }
        Vol vol = new Vol();
        vol.setNumero(req.numero());
        vol.setNombreSiegesDisponibles(req.nombreSiegesDisponibles());
        vol.setPrix(req.prix());
        return VolResponse.from(repository.save(vol));
    }

    @Transactional(readOnly = true)
    public List<VolResponse> findAll(Integer siegesMin) {
        List<Vol> vols = (siegesMin == null)
                ? repository.findAll()
                : repository.findByNombreSiegesDisponiblesGreaterThanEqual(siegesMin);
        return vols.stream().map(VolResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public VolResponse findByNumero(String numero) {
        return VolResponse.from(findVol(numero));
    }

    @Transactional
    public VolResponse update(String numero, UpdateVolRequest req) {
        Vol vol = findVol(numero);
        if (req.nombreSiegesDisponibles() != null) vol.setNombreSiegesDisponibles(req.nombreSiegesDisponibles());
        if (req.prix() != null) vol.setPrix(req.prix());
        return VolResponse.from(repository.save(vol));
    }

    @Transactional
    public void delete(String numero) {
        repository.delete(findVol(numero));
    }

    @Transactional(readOnly = true)
    public DisponibiliteVolResponse verifierDisponibilite(String numero, int nombreSieges) {
        Vol vol = findVol(numero);
        return new DisponibiliteVolResponse(vol.getNumero(), nombreSieges, vol.getNombreSiegesDisponibles(),
                vol.getNombreSiegesDisponibles() >= nombreSieges,
                vol.getPrix().multiply(BigDecimal.valueOf(nombreSieges)));
    }

    @Transactional
    public VolResponse reserver(String numero, SiegesRequest req, String cle) {
        String operation = "reserver:" + numero + ":" + req.nombreSieges();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Vol vol = findVol(numero);
        if (dejaTraitee) {
            return VolResponse.from(vol);
        }
        int disponibles = vol.getNombreSiegesDisponibles();
        if (req.nombreSieges() > disponibles) {
            throw new SiegesInsuffisantsException(numero, req.nombreSieges(), disponibles);
        }
        vol.setNombreSiegesDisponibles(disponibles - req.nombreSieges());
        idempotence.enregistrer(cle, operation);
        return VolResponse.from(repository.saveAndFlush(vol));
    }

    @Transactional
    public VolResponse liberer(String numero, SiegesRequest req, String cle) {
        String operation = "liberer:" + numero + ":" + req.nombreSieges();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Vol vol = findVol(numero);
        if (dejaTraitee) {
            return VolResponse.from(vol);
        }
        vol.setNombreSiegesDisponibles(vol.getNombreSiegesDisponibles() + req.nombreSieges());
        idempotence.enregistrer(cle, operation);
        return VolResponse.from(repository.saveAndFlush(vol));
    }

    private Vol findVol(String numero) {
        return repository.findByNumero(numero).orElseThrow(() -> new VolNotFoundException(numero));
    }
}
