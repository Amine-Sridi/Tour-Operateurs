package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Body of POST /chambres/{id}/reserver. {@code nombrePersonnes} is optional. */
public record ReservationChambreRequest(
        @NotNull @Positive Integer nombreChambres,
        @Positive          Integer nombrePersonnes) {}
