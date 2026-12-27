package tn.enit.touroperateur.vols.dto;

import java.math.BigDecimal;

public record DisponibiliteVolResponse(String numero, int nombreDemande, int nombreDisponible,
                                       boolean disponible, BigDecimal prixTotal) {}
