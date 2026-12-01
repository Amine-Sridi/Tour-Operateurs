package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Body of POST /chambres/{id}/liberer. */
public record LiberationChambreRequest(
        @NotNull @Positive Integer nombreChambres) {}
