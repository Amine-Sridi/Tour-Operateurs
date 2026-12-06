package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code POST /chambres/{id}/reserver}.
 *
 * @param nombreChambres  rooms to book, at least 1
 * @param nombrePersonnes optional; when given, the rooms must hold that many people
 */
public record ReservationChambreRequest(
        @NotNull
        @Positive
        Integer nombreChambres,

        @Positive
        Integer nombrePersonnes) {
}
