package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

public record ChambreResponse(Long id, String type, int capacite, int nombreDisponible, BigDecimal prix) {}
