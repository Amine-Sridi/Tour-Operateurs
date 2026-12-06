package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

/**
 * Answer of {@code GET /chambres/{id}/disponibilite}: always 200, the booleans say whether the booking is possible.
 *
 * @param disponible         enough free rooms
 * @param capaciteSuffisante the rooms hold the requested people (true when no people count was given)
 * @param prixTotal          price of one room times the number of rooms
 */
public record DisponibiliteResponse(Long chambreId,
                                    String type,
                                    int nombreDemande,
                                    int nombreDisponible,
                                    boolean disponible,
                                    boolean capaciteSuffisante,
                                    BigDecimal prixTotal) {
}
