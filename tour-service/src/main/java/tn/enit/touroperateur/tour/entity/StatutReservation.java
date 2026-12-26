package tn.enit.touroperateur.tour.entity;

/** États de la saga. Les deux premiers sont transitoires : la reprise les fait converger vers un état final. */
public enum StatutReservation {
    EN_COURS,
    COMPENSATION_EN_COURS,
    /** Vol, hôtel et paiement réussis. */
    CONFIRMEE,
    /** Refus métier (places, chambres, solde...), tout a été annulé. */
    REFUSEE,
    /** Panne technique, tout a été annulé. */
    ECHOUEE,
    /** Annulée par le client, tout a été annulé et remboursé. */
    ANNULEE,
    /** Un participant a refusé une compensation : une personne doit intervenir. */
    INTERVENTION_REQUISE;

    public boolean estTransitoire() {
        return this == EN_COURS || this == COMPENSATION_EN_COURS;
    }
}
