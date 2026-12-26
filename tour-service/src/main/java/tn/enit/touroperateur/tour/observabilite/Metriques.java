package tn.enit.touroperateur.tour.observabilite;

import org.springframework.stereotype.Component;
import tn.enit.touroperateur.tour.entity.StatutReservation;
import tn.enit.touroperateur.tour.resilience.Disjoncteur;

import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.LongAdder;

/** Compteurs en mémoire, propres à chaque instance, exposés au format texte de Prometheus. */
@Component
public class Metriques {

    private final Map<String, LongAdder> compteurs = new ConcurrentSkipListMap<>();
    private final Map<String, Disjoncteur> disjoncteurs = new ConcurrentSkipListMap<>();

    public void appel(String service, String resultat, long ms) {
        ajouter("tour_appels_total{service=\"" + service + "\",resultat=\"" + resultat + "\"}", 1);
        ajouter("tour_appels_duree_ms_total{service=\"" + service + "\"}", ms);
    }

    public void reservation(StatutReservation statut) {
        ajouter("tour_reservations_total{statut=\"" + statut + "\"}", 1);
    }

    public void suivreDisjoncteur(String service, Disjoncteur disjoncteur) {
        disjoncteurs.put(service, disjoncteur);
    }

    public Map<String, Disjoncteur> disjoncteurs() {
        return disjoncteurs;
    }

    /** {@code etat} : 0 fermé, 1 semi-ouvert, 2 ouvert. */
    public String texte() {
        StringBuilder s = new StringBuilder();
        compteurs.forEach((nom, valeur) -> s.append(nom).append(' ').append(valeur.sum()).append('\n'));
        disjoncteurs.forEach((service, d) -> s.append("tour_disjoncteur_etat{service=\"").append(service)
                .append("\"} ").append(d.etat().ordinal()).append('\n'));
        return s.toString();
    }

    private void ajouter(String nom, long valeur) {
        compteurs.computeIfAbsent(nom, k -> new LongAdder()).add(valeur);
    }
}
