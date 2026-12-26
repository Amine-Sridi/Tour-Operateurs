package tn.enit.touroperateur.tour.client;

/**
 * Panne technique d'un participant.
 * {@code incertain} : au moins une tentative est partie sans réponse exploitable. L'opération a donc
 * peut-être été exécutée, et l'orchestrateur ne doit pas supposer le contraire.
 */
public class ServiceIndisponibleException extends RuntimeException {

    private final String service;
    private final boolean incertain;

    public ServiceIndisponibleException(String service, String message, boolean incertain) {
        super("Service " + service + " indisponible : " + message);
        this.service = service;
        this.incertain = incertain;
    }

    public String getService() { return service; }
    public boolean isIncertain() { return incertain; }
}
