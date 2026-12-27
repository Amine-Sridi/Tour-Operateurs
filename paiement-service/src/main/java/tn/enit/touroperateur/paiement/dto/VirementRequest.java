package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record VirementRequest(
        @NotBlank String compteSource,
        @NotBlank String compteDestination,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal montant,
        @Size(max = 50) String reference) {}
