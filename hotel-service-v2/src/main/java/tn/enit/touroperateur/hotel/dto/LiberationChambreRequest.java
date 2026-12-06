package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Body of {@code POST /chambres/{id}/liberer} (undo of a reservation).
 *
 * @param nombreChambres rooms to give back, at least 1
 */
public record LiberationChambreRequest(
        @NotNull
        @Positive
        Integer nombreChambres) {
}
