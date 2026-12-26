package tn.enit.touroperateur.tour.service;

import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import tn.enit.touroperateur.tour.dto.EvenementResponse;
import tn.enit.touroperateur.tour.dto.ReservationRequest;
import tn.enit.touroperateur.tour.entity.Reservation;
import tn.enit.touroperateur.tour.entity.StatutReservation;
import tn.enit.touroperateur.tour.exception.CleIdempotenceReutiliseeException;
import tn.enit.touroperateur.tour.exception.ReservationNotFoundException;
import tn.enit.touroperateur.tour.observabilite.FiltreCorrelation;
import tn.enit.touroperateur.tour.repository.EvenementRepository;
import tn.enit.touroperateur.tour.repository.ReservationRepository;
import tn.enit.touroperateur.tour.saga.JournalSaga;
import tn.enit.touroperateur.tour.saga.Orchestrateur;

import java.util.List;
import java.util.Optional;

@Service
public class ReservationService {

    public record Resultat(Reservation reservation, boolean rejouee) {}

    private final ReservationRepository reservations;
    private final EvenementRepository evenements;
    private final JournalSaga journal;
    private final Orchestrateur orchestrateur;

    public ReservationService(ReservationRepository reservations, EvenementRepository evenements,
                              JournalSaga journal, Orchestrateur orchestrateur) {
        this.reservations = reservations;
        this.evenements = evenements;
        this.journal = journal;
        this.orchestrateur = orchestrateur;
    }

    /** Avec une clé d'idempotence, renvoyer la même demande ne crée pas une deuxième réservation. */
    public Resultat reserver(String utilisateur, String cle, ReservationRequest req) {
        String empreinte = String.join("|", req.compte(), req.vol(), req.nombreSieges().toString(),
                req.chambreId().toString(), req.nombreChambres().toString(), req.nombrePersonnes().toString());
        if (cle != null) {
            Optional<Resultat> connue = retrouver(utilisateur, cle, empreinte);
            if (connue.isPresent()) {
                return connue.get();
            }
        }
        Reservation nouvelle = new Reservation(utilisateur, cle, empreinte, req.compte(), req.vol(), req.nombreSieges(),
                req.chambreId(), req.nombreChambres(), req.nombrePersonnes(), MDC.get(FiltreCorrelation.CLE_MDC));
        try {
            nouvelle = journal.demarrer(nouvelle);
        } catch (DataIntegrityViolationException e) {
            // Même clé envoyée deux fois au même instant : la contrainte d'unicité a gardé la première.
            return retrouver(utilisateur, cle, empreinte).orElseThrow(() -> e);
        }
        return new Resultat(orchestrateur.executer(nouvelle), false);
    }

    public Reservation lire(String utilisateur, String id) {
        return reservations.findByIdAndProprietaire(id, utilisateur)
                .orElseThrow(() -> new ReservationNotFoundException(id));
    }

    public List<Reservation> lister(String utilisateur, int page, int taille) {
        return reservations.findByProprietaireOrderByCreeLeDesc(utilisateur, PageRequest.of(page, taille));
    }

    public List<EvenementResponse> journal(String utilisateur, String id) {
        lire(utilisateur, id);
        return evenements.findByReservationIdOrderById(id).stream()
                .map(e -> new EvenementResponse(e.getSurvenuLe(), e.getEvenement(), e.getDetail()))
                .toList();
    }

    /** Annuler une réservation déjà annulée renvoie son état : l'opération est idempotente. */
    public Reservation annuler(String utilisateur, String id) {
        Reservation r = lire(utilisateur, id);
        if (r.getStatut() == StatutReservation.ANNULEE || r.getIssue() == StatutReservation.ANNULEE) {
            return r;
        }
        return orchestrateur.compenser(journal.commencerAnnulation(id), false);
    }

    private Optional<Resultat> retrouver(String utilisateur, String cle, String empreinte) {
        return reservations.findByProprietaireAndCleIdempotence(utilisateur, cle).map(r -> {
            if (!r.getEmpreinte().equals(empreinte)) {
                throw new CleIdempotenceReutiliseeException();
            }
            return new Resultat(r, true);
        });
    }
}
