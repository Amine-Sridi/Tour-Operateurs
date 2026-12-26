package tn.enit.touroperateur.tour.resilience;

import java.util.function.LongSupplier;

/** Patron rate limiting (seau de jetons) : {@code parSeconde} requêtes en moyenne, rafale du même nombre. */
public class LimiteurDebit {

    private final int parSeconde;
    private final LongSupplier horlogeNs;
    private double jetons;
    private long dernier;

    public LimiteurDebit(int parSeconde, LongSupplier horlogeNs) {
        this.parSeconde = parSeconde;
        this.horlogeNs = horlogeNs;
        this.jetons = parSeconde;
        this.dernier = horlogeNs.getAsLong();
    }

    public synchronized boolean accepter() {
        long maintenant = horlogeNs.getAsLong();
        jetons = Math.min(parSeconde, jetons + (maintenant - dernier) / 1e9 * parSeconde);
        dernier = maintenant;
        if (jetons < 1) {
            return false;
        }
        jetons--;
        return true;
    }
}
