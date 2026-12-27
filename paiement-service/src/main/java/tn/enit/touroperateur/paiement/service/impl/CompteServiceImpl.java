package tn.enit.touroperateur.paiement.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.paiement.dto.*;
import tn.enit.touroperateur.paiement.entity.Compte;
import tn.enit.touroperateur.paiement.entity.Operation;
import tn.enit.touroperateur.paiement.entity.TypeOperation;
import tn.enit.touroperateur.paiement.exception.CompteAlreadyExistsException;
import tn.enit.touroperateur.paiement.exception.CompteNotFoundException;
import tn.enit.touroperateur.paiement.exception.SoldeInsuffisantException;
import tn.enit.touroperateur.paiement.exception.VirementMemeCompteException;
import tn.enit.touroperateur.paiement.idempotence.Idempotence;
import tn.enit.touroperateur.paiement.mapper.CompteMapper;
import tn.enit.touroperateur.paiement.repository.CompteRepository;
import tn.enit.touroperateur.paiement.repository.OperationRepository;
import tn.enit.touroperateur.paiement.service.CompteService;

@Service
public class CompteServiceImpl implements CompteService {

    private final CompteRepository compteRepository;
    private final OperationRepository operationRepository;
    private final CompteMapper mapper;
    private final Idempotence idempotence;

    public CompteServiceImpl(CompteRepository compteRepository,
                             OperationRepository operationRepository,
                             CompteMapper mapper,
                             Idempotence idempotence) {
        this.compteRepository = compteRepository;
        this.operationRepository = operationRepository;
        this.mapper = mapper;
        this.idempotence = idempotence;
    }

    // UC-P1
    @Override
    @Transactional
    public CompteResponse createCompte(CreateCompteRequest req) {
        if (compteRepository.existsByNumero(req.numero())) {
            throw new CompteAlreadyExistsException(req.numero());
        }
        Compte compte = compteRepository.save(mapper.toEntity(req));
        if (compte.getSolde().compareTo(BigDecimal.ZERO) > 0) {
            enregistrerOperation(compte, TypeOperation.CREDIT, compte.getSolde(), null);
        }
        return mapper.toResponse(compte);
    }

    // UC-P2
    @Override
    @Transactional(readOnly = true)
    public List<CompteResponse> getAllComptes() {
        return compteRepository.findAll().stream().map(mapper::toResponse).toList();
    }

    // UC-P3
    @Override
    @Transactional(readOnly = true)
    public CompteResponse getCompte(String numero) {
        return mapper.toResponse(findCompte(numero));
    }

    // UC-P4
    @Override
    @Transactional
    public CompteResponse updateSolde(String numero, UpdateSoldeRequest req) {
        Compte compte = findCompte(numero);
        BigDecimal nouveau = montant(req.solde());
        BigDecimal ecart = nouveau.subtract(compte.getSolde());
        compte.setSolde(nouveau);
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.AJUSTEMENT, ecart, null);
        return mapper.toResponse(compte);
    }

    // UC-P5
    @Override
    @Transactional
    public void deleteCompte(String numero) {
        compteRepository.delete(findCompte(numero));
    }

    // UC-P6
    @Override
    @Transactional
    public CompteResponse debiter(String numero, MontantRequest req, String cle) {
        BigDecimal m = montant(req.montant());
        String operation = "debit:" + numero + ":" + m.toPlainString();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Compte compte = findCompte(numero);
        if (dejaTraitee) {
            return mapper.toResponse(compte);
        }
        exigerSolde(compte, m);
        idempotence.enregistrer(cle, operation);
        compte.setSolde(compte.getSolde().subtract(m));
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.DEBIT, m, req.reference());
        return mapper.toResponse(compte);
    }

    // UC-P7
    @Override
    @Transactional
    public CompteResponse crediter(String numero, MontantRequest req, String cle) {
        BigDecimal m = montant(req.montant());
        String operation = "credit:" + numero + ":" + m.toPlainString();
        boolean dejaTraitee = idempotence.dejaTraitee(cle, operation);
        Compte compte = findCompte(numero);
        if (dejaTraitee) {
            return mapper.toResponse(compte);
        }
        idempotence.enregistrer(cle, operation);
        compte.setSolde(compte.getSolde().add(m));
        compteRepository.save(compte);
        enregistrerOperation(compte, TypeOperation.CREDIT, m, req.reference());
        return mapper.toResponse(compte);
    }

    // UC-P8 : une seule transaction pour les deux comptes
    @Override
    @Transactional
    public VirementResponse virement(VirementRequest req) {
        if (req.compteSource().equals(req.compteDestination())) {
            throw new VirementMemeCompteException(req.compteSource());
        }
        Compte source = findCompte(req.compteSource());
        Compte destination = findCompte(req.compteDestination());
        BigDecimal m = montant(req.montant());

        exigerSolde(source, m);
        source.setSolde(source.getSolde().subtract(m));
        compteRepository.save(source);
        enregistrerOperation(source, TypeOperation.VIREMENT_EMIS, m, req.reference());

        destination.setSolde(destination.getSolde().add(m));
        compteRepository.save(destination);
        enregistrerOperation(destination, TypeOperation.VIREMENT_RECU, m, req.reference());

        return new VirementResponse(mapper.toResponse(source), mapper.toResponse(destination), req.reference());
    }

    // UC-P9 : lecture seule, aucune modification
    @Override
    @Transactional(readOnly = true)
    public SoldeCheckResponse soldeSuffisant(String numero, BigDecimal montant) {
        Compte compte = findCompte(numero);
        BigDecimal m = montant(montant);
        boolean suffisant = compte.getSolde().compareTo(m) >= 0;
        return new SoldeCheckResponse(compte.getNumero(), mapper.toResponse(compte).solde(), m, suffisant);
    }

    // UC-P10 : du plus recent au plus ancien
    @Override
    @Transactional(readOnly = true)
    public List<OperationResponse> getOperations(String numero) {
        findCompte(numero);
        return operationRepository.findByCompteNumeroOrderByDateOperationDescIdDesc(numero)
                .stream().map(mapper::toResponse).toList();
    }

    private Compte findCompte(String numero) {
        return compteRepository.findByNumero(numero).orElseThrow(() -> new CompteNotFoundException(numero));
    }

    /** Verifie au moment du debit, dans la meme transaction : solde-suffisant seul ne garantit rien. */
    private static void exigerSolde(Compte compte, BigDecimal montant) {
        if (compte.getSolde().compareTo(montant) < 0) {
            throw new SoldeInsuffisantException(compte.getNumero(), montant);
        }
    }

    private void enregistrerOperation(Compte c, TypeOperation type, BigDecimal montant, String reference) {
        Operation op = new Operation();
        op.setCompte(c);
        op.setType(type);
        op.setMontant(montant);
        op.setSoldeApres(c.getSolde());
        op.setReference(reference);
        op.setDateOperation(LocalDateTime.now());
        c.getOperations().add(op);
        operationRepository.save(op);
    }

    private static BigDecimal montant(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
