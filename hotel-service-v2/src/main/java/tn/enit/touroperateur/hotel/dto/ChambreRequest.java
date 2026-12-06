package tn.enit.touroperateur.hotel.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/**
 * Body of {@code POST /chambres} and {@code PUT /chambres/{id}}.
 *
 * @param type             upper-case code, 3 to 30 letters or underscores (SIMPLE, DOUBLE, ...)
 * @param capacite         people per room, 1 to 10
 * @param nombreDisponible free rooms, 0 or more
 * @param prix             price of one room, 0 or more, at most 2 decimals
 */
public record ChambreRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Z_]{3,30}$")
        String type,

        @NotNull
        @Min(1)
        @Max(10)
        Integer capacite,

        @NotNull
        @PositiveOrZero
        Integer nombreDisponible,

        @NotNull
        @PositiveOrZero
        @Digits(integer = 8, fraction = 2)
        BigDecimal prix) {
}
