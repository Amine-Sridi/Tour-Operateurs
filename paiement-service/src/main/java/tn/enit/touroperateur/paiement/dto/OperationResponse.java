package tn.enit.touroperateur.paiement.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import tn.enit.touroperateur.paiement.entity.TypeOperation;

public record OperationResponse(Long id, TypeOperation type, BigDecimal montant,
                                BigDecimal soldeApres, String reference, LocalDateTime dateOperation) {}
