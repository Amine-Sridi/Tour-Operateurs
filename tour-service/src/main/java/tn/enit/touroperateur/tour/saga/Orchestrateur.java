package tn.enit.touroperateur.tour.saga;

import org.springframework.stereotype.Service;
import tn.enit.touroperateur.tour.client.Participants;
import tn.enit.touroperateur.tour.client.Participants.Disponibilite;
import tn.enit.touroperateur.tour.client.RefusMetierException;
import tn.enit.touroperateur.tour.client.ServiceIndisponibleException;
import tn.enit.touroperateur.tour.entity.*;

import java.math.BigDecimal;

/**
 * Saga orchestrée : vol, puis hôtel, puis paiement. En cas d'échec, les étapes déjà faites sont compensées
 * dans l'ordre inverse. Chaque étape est une transaction locale du participant.
 */
@Service
public class Orchestrateur {

    private final Participants participants;
    private final JournalSaga journal;

    public Orchestrateur(Participants participants, JournalSaga journal) {
        this.participants = participants;
        this.journal = journal;
    }

    /** Exécute la saga d'une réservation déjà enregistrée. Renvoie son état, final ou à reprendre. */
    public Reservation executer(Reservation r) {
        try {
            r = journal.fixerMontant(r, verifier(r));
            for (TypeEtape type : TypeEtape.values()) {
                r = journal.marquer(r, type, StatutEtape.EN_COURS, null);
                try {
                    faire(r, type);
                } catch (RefusMetierException e) {
                    r = journal.marquer(r, type, StatutEtape.NON_FAITE, e.getCode());
                    throw e;
                } catch (ServiceIndisponibleException e) {
                    r = journal.marquer(r, type, e.isIncertain() ? StatutEtape.INCERTAINE : StatutEtape.NON_FAITE,
                            e.getMessage());
                    throw e;
                }
                if (type != TypeEtape.PAIEMENT) {
                    r = journal.marquer(r, type, StatutEtape.FAITE, null);
                }
            }
            return journal.confirmer(r);
        } catch (RefusMetierException e) {
            return compenser(journal.commencerCompensation(r, StatutReservation.REFUSEE, e.getCode(), e.getMessage()), false);
        } catch (ServiceIndisponibleException e) {
            return compenser(journal.commencerCompensation(r, StatutReservation.ECHOUEE,
                    "SERVICE_INDISPONIBLE", e.getMessage()), false);
        }
    }

    /**
     * Annule les étapes faites, en ordre inverse. Une étape en échec n'empêche pas de compenser les autres.
     *
     * @param leverLesDoutes vrai pendant la reprise : on rejoue une étape incertaine avec la même clé
     *                       d'idempotence pour connaître son résultat, puis on la compense si elle est faite
     */
    public Reservation compenser(Reservation r, boolean leverLesDoutes) {
        boolean resteAFaire = false;
        TypeEtape[] types = TypeEtape.values();
        for (int i = types.length - 1; i >= 0; i--) {
            TypeEtape type = types[i];
            try {
                StatutEtape statut = r.etape(type).getStatut();
                if (statut == StatutEtape.EN_COURS || statut == StatutEtape.INCERTAINE) {
                    if (!leverLesDoutes) {
                        resteAFaire = true;
                        continue;
                    }
                    r = leverLeDoute(r, type);
                }
                if (r.etape(type).getStatut() == StatutEtape.FAITE) {
                    defaire(r, type);
                    r = journal.marquer(r, type, StatutEtape.COMPENSEE, null);
                }
            } catch (ServiceIndisponibleException e) {
                resteAFaire = true;
            } catch (RefusMetierException e) {
                r = journal.marquer(r, type, StatutEtape.COMPENSATION_REFUSEE, e.getCode() + " : " + e.getMessage());
            }
        }
        return resteAFaire ? journal.planifierReprise(r) : journal.cloreCompensation(r);
    }

    private Reservation leverLeDoute(Reservation r, TypeEtape type) {
        try {
            faire(r, type);
            return journal.marquer(r, type, StatutEtape.FAITE, "doute levé : l'opération est faite");
        } catch (RefusMetierException e) {
            return journal.marquer(r, type, StatutEtape.NON_FAITE, "doute levé : " + e.getCode());
        }
    }

    /** Vérifications en lecture seule : évitent de lancer une saga perdue d'avance, et donnent le prix. */
    private BigDecimal verifier(Reservation r) {
        Disponibilite vol = participants.disponibiliteVol(r.getVol(), r.getNombreSieges());
        if (!vol.disponible()) {
            throw new RefusMetierException(422, "SIEGES_INSUFFISANTS", "Vol " + r.getVol() + " : "
                    + r.getNombreSieges() + " demandés, " + vol.nombreDisponible() + " disponibles");
        }
        Disponibilite chambre = participants.disponibiliteChambre(r.getChambreId(), r.getNombreChambres(), r.getNombrePersonnes());
        if (!chambre.disponible()) {
            throw new RefusMetierException(422, "CHAMBRES_INDISPONIBLES", "Chambre " + r.getChambreId() + " : "
                    + r.getNombreChambres() + " demandées, " + chambre.nombreDisponible() + " disponibles");
        }
        if (!chambre.capaciteSuffisante()) {
            throw new RefusMetierException(422, "CAPACITE_INSUFFISANTE", r.getNombreChambres()
                    + " chambre(s) ne suffisent pas pour " + r.getNombrePersonnes() + " personnes");
        }
        BigDecimal total = vol.prixTotal().add(chambre.prixTotal());
        if (!participants.soldeSuffisant(r.getCompte(), total)) {
            throw new RefusMetierException(422, "SOLDE_INSUFFISANT",
                    "Le solde du compte " + r.getCompte() + " ne couvre pas " + total.toPlainString());
        }
        return total;
    }

    private void faire(Reservation r, TypeEtape type) {
        String cle = r.cle(type, "faire");
        switch (type) {
            case VOL -> participants.reserverSieges(r.getVol(), r.getNombreSieges(), cle);
            case HOTEL -> participants.reserverChambres(r.getChambreId(), r.getNombreChambres(), r.getNombrePersonnes(), cle);
            case PAIEMENT -> participants.debiter(r.getCompte(), r.getMontantTotal(), r.getId(), cle);
        }
    }

    private void defaire(Reservation r, TypeEtape type) {
        String cle = r.cle(type, "defaire");
        switch (type) {
            case VOL -> participants.libererSieges(r.getVol(), r.getNombreSieges(), cle);
            case HOTEL -> participants.libererChambres(r.getChambreId(), r.getNombreChambres(), cle);
            case PAIEMENT -> participants.crediter(r.getCompte(), r.getMontantTotal(), r.getId(), cle);
        }
    }
}
