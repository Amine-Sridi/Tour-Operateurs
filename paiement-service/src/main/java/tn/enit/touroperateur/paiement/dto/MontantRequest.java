package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** La reference est optionnelle. */
public record MontantRequest(
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal montant,
        @Size(max = 50) String reference) {}
