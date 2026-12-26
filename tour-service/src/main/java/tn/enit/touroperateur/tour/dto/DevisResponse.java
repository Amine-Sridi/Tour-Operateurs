package tn.enit.touroperateur.tour.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Réponse agrégée. Si un service ne répond pas, sa partie est {@code null}, son nom est dans
 * {@code servicesIndisponibles} et le total n'est pas calculé (mode dégradé).
 */
public record DevisResponse(Partie vol, Partie hotel, BigDecimal montantTotal, boolean reservable,
                            List<String> servicesIndisponibles) {

    public record Partie(boolean disponible, int nombreDisponible, BigDecimal prix) {}
}
