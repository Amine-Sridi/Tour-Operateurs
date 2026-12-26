package tn.enit.touroperateur.tour.saga;

/** Une autre exécution (reprise ou autre instance) a pris la main sur cette saga : on s'arrête. */
public class VerrouPerduException extends RuntimeException {
    public VerrouPerduException(String reservationId) {
        super("La saga " + reservationId + " est poursuivie par une autre exécution");
    }
}
