package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;

/** Correction administrative du solde. */
public record UpdateSoldeRequest(BigDecimal solde) {}
