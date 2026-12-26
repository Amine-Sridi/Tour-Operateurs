package tn.enit.touroperateur.tour.dto;

import jakarta.validation.constraints.*;

/** Demande de réservation d'un tour. Aucun prix : il est calculé par le serveur. */
public record ReservationRequest(
        @NotNull @Pattern(regexp = "^[A-Z0-9-]{3,20}$") String compte,
        @NotNull @Pattern(regexp = "^[A-Z0-9]{3,10}$") String vol,
        @NotNull @Min(1) @Max(50) Integer nombreSieges,
        @NotNull @Positive Long chambreId,
        @NotNull @Min(1) @Max(50) Integer nombreChambres,
        @NotNull @Min(1) @Max(100) Integer nombrePersonnes) {
}
