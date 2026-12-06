package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;

public record SoldeCheckResponse(String numero, BigDecimal solde, BigDecimal montantDemande, boolean suffisant) {}
