package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;

public record CreateCompteRequest(String numero, BigDecimal soldeInitial) {}
