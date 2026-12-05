package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;

/** La reference est optionnelle. */
public record MontantRequest(BigDecimal montant, String reference) {}
