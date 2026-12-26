package tn.enit.touroperateur.tour.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import tn.enit.touroperateur.tour.config.TourProperties;
import tn.enit.touroperateur.tour.observabilite.Metriques;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/** Les trois microservices participants, vus à travers leur contrat REST. */
@Component
public class Participants {

    public record Disponibilite(boolean disponible, boolean capaciteSuffisante, int nombreDisponible,
                                BigDecimal prixTotal) {}

    private final ServiceDistant vols;
    private final ServiceDistant hotel;
    private final ServiceDistant paiement;

    public Participants(TourProperties p, ObjectMapper json, Metriques metriques) {
        this.vols = new ServiceDistant("vols", p.services().vols().url(), p.resilience(), json, metriques);
        this.hotel = new ServiceDistant("hotel", p.services().hotel().url(), p.resilience(), json, metriques);
        this.paiement = new ServiceDistant("paiement", p.services().paiement().url(), p.resilience(), json, metriques);
    }

    // ---------- vérifications (lecture seule) ----------

    public Disponibilite disponibiliteVol(String numero, int sieges) {
        return disponibilite(vols.lire("/api/v1/vols/" + numero + "/disponibilite?sieges=" + sieges));
    }

    public Disponibilite disponibiliteChambre(long id, int chambres, int personnes) {
        return disponibilite(hotel.lire("/api/v1/chambres/" + id + "/disponibilite?chambres=" + chambres
                + "&personnes=" + personnes));
    }

    public boolean soldeSuffisant(String compte, BigDecimal montant) {
        return paiement.lire("/api/v1/comptes/" + compte + "/solde-suffisant?montant=" + montant.toPlainString())
                .path("suffisant").asBoolean();
    }

    // ---------- transactions locales et leurs compensations ----------

    public void reserverSieges(String numero, int sieges, String cle) {
        vols.ecrire("/api/v1/vols/" + numero + "/reserver", Map.of("nombreSieges", sieges), cle);
    }

    public void libererSieges(String numero, int sieges, String cle) {
        vols.ecrire("/api/v1/vols/" + numero + "/liberer", Map.of("nombreSieges", sieges), cle);
    }

    public void reserverChambres(long id, int chambres, int personnes, String cle) {
        hotel.ecrire("/api/v1/chambres/" + id + "/reserver",
                Map.of("nombreChambres", chambres, "nombrePersonnes", personnes), cle);
    }

    public void libererChambres(long id, int chambres, String cle) {
        hotel.ecrire("/api/v1/chambres/" + id + "/liberer", Map.of("nombreChambres", chambres), cle);
    }

    public void debiter(String compte, BigDecimal montant, String reference, String cle) {
        paiement.ecrire("/api/v1/comptes/" + compte + "/debit",
                Map.of("montant", montant, "reference", reference), cle);
    }

    public void crediter(String compte, BigDecimal montant, String reference, String cle) {
        paiement.ecrire("/api/v1/comptes/" + compte + "/credit",
                Map.of("montant", montant, "reference", reference), cle);
    }

    private static Disponibilite disponibilite(JsonNode n) {
        return new Disponibilite(n.path("disponible").asBoolean(), n.path("capaciteSuffisante").asBoolean(true),
                n.path("nombreDisponible").asInt(),
                new BigDecimal(n.path("prixTotal").asText("0")).setScale(2, RoundingMode.HALF_UP));
    }
}
