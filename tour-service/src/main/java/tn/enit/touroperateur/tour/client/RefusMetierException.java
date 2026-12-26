package tn.enit.touroperateur.tour.client;

/** Réponse 4xx d'un participant : il a compris la demande et l'a refusée. Rien n'a été modifié chez lui. */
public class RefusMetierException extends RuntimeException {

    private final int statut;
    private final String code;

    public RefusMetierException(int statut, String code, String message) {
        super(message);
        this.statut = statut;
        this.code = code;
    }

    public int getStatut() { return statut; }
    public String getCode() { return code; }
}
