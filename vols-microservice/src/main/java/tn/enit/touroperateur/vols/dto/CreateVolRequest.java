package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record CreateVolRequest(
        @NotNull @Pattern(regexp = "^[A-Z0-9]{3,10}$") String numero,
        @NotNull @PositiveOrZero Integer nombreSiegesDisponibles,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}
