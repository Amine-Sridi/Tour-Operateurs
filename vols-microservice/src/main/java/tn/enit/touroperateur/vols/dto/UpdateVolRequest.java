package tn.enit.touroperateur.vols.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

// numero is immutable; a missing field keeps its current value
public record UpdateVolRequest(
        @PositiveOrZero Integer nombreSiegesDisponibles,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal prix) {}
