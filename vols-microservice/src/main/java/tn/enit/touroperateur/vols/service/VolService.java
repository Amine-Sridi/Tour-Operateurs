package tn.enit.touroperateur.vols.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.vols.dto.CreateVolRequest;
import tn.enit.touroperateur.vols.dto.UpdateVolRequest;
import tn.enit.touroperateur.vols.dto.VolResponse;
import tn.enit.touroperateur.vols.entity.Vol;
import tn.enit.touroperateur.vols.repository.VolRepository;

import java.util.List;

@Service
public class VolService {

    private final VolRepository repository;

    public VolService(VolRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public VolResponse create(CreateVolRequest req) {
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

    private Vol findVol(String numero) {
        return repository.findByNumero(numero).orElseThrow();
    }
}
