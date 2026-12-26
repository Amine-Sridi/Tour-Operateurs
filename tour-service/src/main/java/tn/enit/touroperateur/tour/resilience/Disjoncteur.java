package tn.enit.touroperateur.tour.resilience;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.LongSupplier;

/**
 * Patron circuit breaker. FERME : tout passe et on observe les derniers appels.
 * OUVERT : échec immédiat, sans appel réseau. SEMI_OUVERT : quelques essais décident de la suite.
 */
public class Disjoncteur {

    public enum Etat { FERME, SEMI_OUVERT, OUVERT }

    private final int fenetre;
    private final int minimum;
    private final int seuilEchec;
    private final long ouvertureMs;
    private final int essaisMax;
    private final LongSupplier horlogeMs;

    private final Deque<Boolean> echecs = new ArrayDeque<>();
    private Etat etat = Etat.FERME;
    private long ouvertDepuis;
    private int essaisLances;
    private int essaisReussis;

    public Disjoncteur(int fenetre, int minimum, int seuilEchec, long ouvertureMs, int essaisMax,
                       LongSupplier horlogeMs) {
        this.fenetre = fenetre;
        this.minimum = minimum;
        this.seuilEchec = seuilEchec;
        this.ouvertureMs = ouvertureMs;
        this.essaisMax = essaisMax;
        this.horlogeMs = horlogeMs;
    }

    /** À appeler avant chaque appel ; si la réponse est vraie, appeler ensuite succes() ou echec(). */
    public synchronized boolean autoriser() {
        if (etat == Etat.OUVERT && horlogeMs.getAsLong() - ouvertDepuis >= ouvertureMs) {
            etat = Etat.SEMI_OUVERT;
            essaisLances = 0;
            essaisReussis = 0;
        }
        return switch (etat) {
            case FERME -> true;
            case OUVERT -> false;
            case SEMI_OUVERT -> essaisLances < essaisMax && ++essaisLances > 0;
        };
    }

    public synchronized void succes() {
        if (etat == Etat.SEMI_OUVERT) {
            if (++essaisReussis >= essaisMax) {
                etat = Etat.FERME;
                echecs.clear();
            }
        } else if (etat == Etat.FERME) {
            observer(false);
        }
    }

    public synchronized void echec() {
        if (etat == Etat.SEMI_OUVERT) {
            ouvrir();
        } else if (etat == Etat.FERME) {
            observer(true);
            long nombre = echecs.stream().filter(e -> e).count();
            if (echecs.size() >= minimum && nombre * 100 >= (long) seuilEchec * echecs.size()) {
                ouvrir();
            }
        }
    }

    public synchronized Etat etat() {
        return etat;
    }

    private void observer(boolean echec) {
        echecs.addLast(echec);
        if (echecs.size() > fenetre) {
            echecs.removeFirst();
        }
    }

    private void ouvrir() {
        etat = Etat.OUVERT;
        ouvertDepuis = horlogeMs.getAsLong();
        echecs.clear();
    }
}
