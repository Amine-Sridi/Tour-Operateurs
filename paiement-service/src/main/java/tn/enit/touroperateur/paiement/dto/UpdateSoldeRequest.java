package tn.enit.touroperateur.paiement.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

/** Correction administrative du solde. */
public record UpdateSoldeRequest(@NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal solde) {}
