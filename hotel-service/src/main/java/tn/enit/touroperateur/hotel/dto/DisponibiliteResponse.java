package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

public record DisponibiliteResponse(Long chambreId, String type, int nombreDemande, int nombreDisponible,
                                    boolean disponible, boolean capaciteSuffisante, BigDecimal prixTotal) {}
