package tn.enit.touroperateur.tour.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.tour.config.TourProperties;
import tn.enit.touroperateur.tour.entity.*;
import tn.enit.touroperateur.tour.exception.ReservationNonAnnulableException;
import tn.enit.touroperateur.tour.observabilite.Metriques;
import tn.enit.touroperateur.tour.repository.EvenementRepository;
import tn.enit.touroperateur.tour.repository.ReservationRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Écrit chaque changement d'état de la saga dans une transaction locale courte.
 * Aucun appel réseau n'a lieu pendant ces transactions : elles encadrent les appels sans les contenir.
 */
@Service
public class JournalSaga {

    private static final Logger log = LoggerFactory.getLogger(JournalSaga.class);

    private final ReservationRepository reservations;
    private final EvenementRepository evenements;
    private final TourProperties.Reprise reglages;
    private final Metriques metriques;

    public JournalSaga(ReservationRepository reservations, EvenementRepository evenements,
                       TourProperties proprietes, Metriques metriques) {
        this.reservations = reservations;
        this.evenements = evenements;
        this.reglages = proprietes.reprise();
        this.metriques = metriques;
    }

    @Transactional
    public Reservation demarrer(Reservation r) {
        verrouiller(r, UUID.randomUUID().toString());
        tracer(r, "RESERVATION_CREEE", r.getNombreSieges() + " siège(s) sur " + r.getVol() + ", "
                + r.getNombreChambres() + " chambre(s) n°" + r.getChambreId());
        return reservations.saveAndFlush(r);
    }

    @Transactional
    public Reservation fixerMontant(Reservation r, BigDecimal montant) {
        Reservation x = charger(r);
        x.setMontantTotal(montant);
        return enregistrer(x, "PRIX_CALCULE", montant.toPlainString());
    }

    @Transactional
    public Reservation marquer(Reservation r, TypeEtape type, StatutEtape statut, String detail) {
        Reservation x = charger(r);
        x.etape(type).setStatut(statut);
        return enregistrer(x, type + "_" + statut, detail);
    }

    /** Dernière étape et confirmation dans la même transaction : pas d'état « payé mais non confirmé ». */
    @Transactional
    public Reservation confirmer(Reservation r) {
        Reservation x = charger(r);
        x.etape(TypeEtape.PAIEMENT).setStatut(StatutEtape.FAITE);
        tracer(x, "PAIEMENT_FAITE", null);
        return terminer(x, StatutReservation.CONFIRMEE);
    }

    @Transactional
    public Reservation commencerCompensation(Reservation r, StatutReservation issue, String code, String message) {
        Reservation x = charger(r);
        x.setStatut(StatutReservation.COMPENSATION_EN_COURS);
        x.setIssue(issue);
        x.setErreur(code, message);
        return enregistrer(x, "COMPENSATION_DEMARREE", code + " : " + message);
    }

    /** Annulation demandée par le client : seulement depuis CONFIRMEE. */
    @Transactional
    public Reservation commencerAnnulation(String id) {
        Reservation x = reservations.findById(id).orElseThrow();
        if (x.getStatut() != StatutReservation.CONFIRMEE) {
            throw new ReservationNonAnnulableException(id, x.getStatut());
        }
        verrouiller(x, UUID.randomUUID().toString());
        x.setStatut(StatutReservation.COMPENSATION_EN_COURS);
        x.setIssue(StatutReservation.ANNULEE);
        x.setReprises(0);
        return enregistrer(x, "ANNULATION_DEMANDEE", null);
    }

    /** Toutes les étapes sont réglées : la saga atteint son état final. */
    @Transactional
    public Reservation cloreCompensation(Reservation r) {
        Reservation x = charger(r);
        boolean refus = x.getEtapes().stream().anyMatch(e -> e.getStatut() == StatutEtape.COMPENSATION_REFUSEE);
        return terminer(x, refus ? StatutReservation.INTERVENTION_REQUISE : x.getIssue());
    }

    /** Il reste une étape à régler : on rend la main et on programme la prochaine tentative. */
    @Transactional
    public Reservation planifierReprise(Reservation r) {
        Reservation x = charger(r);
        long attente = Math.min(reglages.attenteMaxMs(),
                reglages.attenteInitialeMs() << Math.min(x.getReprises(), 10));
        x.setReprises(x.getReprises() + 1);
        liberer(x);
        x.setProchaineReprise(Instant.now().plusMillis(attente));
        tracer(x, "REPRISE_PLANIFIEE", "dans " + attente + " ms");
        return reservations.saveAndFlush(x);
    }

    /**
     * Prend la main sur une saga abandonnée. Si deux instances essaient en même temps, le verrou optimiste
     * ({@code @Version}) n'en laisse passer qu'une.
     */
    @Transactional
    public Optional<Reservation> reprendre(String id) {
        Reservation x = reservations.findById(id).orElseThrow();
        Instant maintenant = Instant.now();
        if (!x.getStatut().estTransitoire()
                || x.getVerrouJusqua() != null && x.getVerrouJusqua().isAfter(maintenant)) {
            return Optional.empty();
        }
        verrouiller(x, UUID.randomUUID().toString());
        tracer(x, "REPRISE", "tentative " + (x.getReprises() + 1));
        if (x.getStatut() == StatutReservation.EN_COURS) {
            x.setStatut(StatutReservation.COMPENSATION_EN_COURS);
            x.setIssue(StatutReservation.ECHOUEE);
            x.setErreur("SAGA_INTERROMPUE", "Réservation interrompue avant la fin, annulée automatiquement");
        }
        return Optional.of(reservations.saveAndFlush(x));
    }

    private Reservation charger(Reservation r) {
        Reservation x = reservations.findById(r.getId()).orElseThrow();
        if (x.getDetenteur() == null || !x.getDetenteur().equals(r.getDetenteur())) {
            throw new VerrouPerduException(r.getId());
        }
        verrouiller(x, x.getDetenteur());
        return x;
    }

    private Reservation enregistrer(Reservation x, String evenement, String detail) {
        tracer(x, evenement, detail);
        return reservations.saveAndFlush(x);
    }

    private Reservation terminer(Reservation x, StatutReservation statut) {
        x.setStatut(statut);
        liberer(x);
        x.setProchaineReprise(null);
        Reservation enregistree = enregistrer(x, statut.name(), x.getCodeErreur());
        metriques.reservation(statut);
        return enregistree;
    }

    private void verrouiller(Reservation x, String detenteur) {
        x.setDetenteur(detenteur);
        x.setVerrouJusqua(Instant.now().plusMillis(reglages.verrouMs()));
        x.setMajLe(Instant.now());
    }

    private void liberer(Reservation x) {
        x.setDetenteur(null);
        x.setVerrouJusqua(null);
    }

    private void tracer(Reservation x, String evenement, String detail) {
        evenements.save(new EvenementSaga(x.getId(), evenement, detail));
        log.info("saga {} {}{}", x.getId(), evenement, detail == null ? "" : " (" + detail + ")");
    }
}
