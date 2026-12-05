package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;

public record VirementRequest(String compteSource, String compteDestination,
                              BigDecimal montant, String reference) {}
