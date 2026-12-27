package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record CreateCompteRequest(
        @NotNull @Pattern(regexp = "^[A-Z0-9-]{3,20}$") String numero,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal soldeInitial) {}
