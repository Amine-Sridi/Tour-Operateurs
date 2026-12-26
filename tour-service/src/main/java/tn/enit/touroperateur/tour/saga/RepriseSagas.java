package tn.enit.touroperateur.tour.saga;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tn.enit.touroperateur.tour.entity.StatutReservation;
import tn.enit.touroperateur.tour.observabilite.FiltreCorrelation;
import tn.enit.touroperateur.tour.repository.ReservationRepository;

import java.time.Instant;
import java.util.List;

/**
 * Garantit la convergence : tant qu'une saga n'a pas atteint un état final, elle est reprise,
 * y compris après un arrêt brutal de l'orchestrateur.
 */
@Component
public class RepriseSagas {

    private static final Logger log = LoggerFactory.getLogger(RepriseSagas.class);
    private static final List<StatutReservation> INACHEVEES =
            List.of(StatutReservation.EN_COURS, StatutReservation.COMPENSATION_EN_COURS);

    private final ReservationRepository reservations;
    private final JournalSaga journal;
    private final Orchestrateur orchestrateur;

    public RepriseSagas(ReservationRepository reservations, JournalSaga journal, Orchestrateur orchestrateur) {
        this.reservations = reservations;
        this.journal = journal;
        this.orchestrateur = orchestrateur;
    }

    @Scheduled(fixedDelayString = "${tour.reprise.intervalle-ms}", initialDelayString = "${tour.reprise.intervalle-ms}")
    public void reprendre() {
        for (String id : reservations.aReprendre(INACHEVEES, Instant.now(), PageRequest.of(0, 20))) {
            try {
                journal.reprendre(id).ifPresent(r -> {
                    MDC.put(FiltreCorrelation.CLE_MDC, r.getCorrelationId());
                    orchestrateur.compenser(r, true);
                });
            } catch (OptimisticLockingFailureException | VerrouPerduException e) {
                log.info("saga {} déjà reprise ailleurs", id);
            } catch (RuntimeException e) {
                log.error("reprise de la saga {} en erreur, nouvel essai après expiration du verrou", id, e);
            } finally {
                MDC.remove(FiltreCorrelation.CLE_MDC);
            }
        }
    }
}
