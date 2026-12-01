package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** Body of POST and PUT /chambres. */
public record ChambreRequest(
        @NotBlank @Pattern(regexp = "^[A-Z_]{3,30}$") String type,
        @NotNull @Min(1) @Max(10)                     Integer capacite,
        @NotNull @PositiveOrZero                      Integer nombreDisponible,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}
