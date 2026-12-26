package tn.enit.touroperateur.tour.entity;

public enum StatutEtape {
    A_FAIRE,
    /** Écrit AVANT l'appel : après un arrêt brutal, on sait qu'un appel a pu partir. */
    EN_COURS,
    FAITE,
    /** Le participant a refusé ou n'a jamais été joint : rien à compenser. */
    NON_FAITE,
    /** Appel parti sans réponse exploitable : la reprise lèvera le doute. */
    INCERTAINE,
    COMPENSEE,
    COMPENSATION_REFUSEE
}
