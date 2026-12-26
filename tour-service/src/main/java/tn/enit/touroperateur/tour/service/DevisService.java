package tn.enit.touroperateur.tour.service;

import org.springframework.stereotype.Service;
import tn.enit.touroperateur.tour.client.Participants;
import tn.enit.touroperateur.tour.client.Participants.Disponibilite;
import tn.enit.touroperateur.tour.client.ServiceIndisponibleException;
import tn.enit.touroperateur.tour.dto.DevisResponse;
import tn.enit.touroperateur.tour.dto.DevisResponse.Partie;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Patrons aggregator (une réponse pour deux services) et fallback (réponse partielle si l'un est en panne). */
@Service
public class DevisService {

    private final Participants participants;

    public DevisService(Participants participants) {
        this.participants = participants;
    }

    public DevisResponse calculer(String vol, int sieges, long chambreId, int chambres, int personnes) {
        List<String> indisponibles = new ArrayList<>();
        Partie partieVol = tenter(() -> participants.disponibiliteVol(vol, sieges), indisponibles);
        Partie partieHotel = tenter(() -> participants.disponibiliteChambre(chambreId, chambres, personnes), indisponibles);
        boolean complet = indisponibles.isEmpty();
        return new DevisResponse(partieVol, partieHotel,
                complet ? partieVol.prix().add(partieHotel.prix()) : null,
                complet && partieVol.disponible() && partieHotel.disponible(),
                indisponibles);
    }

    private static Partie tenter(Supplier<Disponibilite> appel, List<String> indisponibles) {
        try {
            Disponibilite d = appel.get();
            return new Partie(d.disponible() && d.capaciteSuffisante(), d.nombreDisponible(), d.prixTotal());
        } catch (ServiceIndisponibleException e) {
            indisponibles.add(e.getService());
            return null;
        }
    }
}
