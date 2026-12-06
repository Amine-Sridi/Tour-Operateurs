package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CompteResponse(Long id, String numero, BigDecimal solde, LocalDateTime dateCreation) {}
