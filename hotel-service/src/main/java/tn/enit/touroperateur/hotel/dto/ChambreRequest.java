package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

public record ChambreRequest(String type, Integer capacite, Integer nombreDisponible, BigDecimal prix) {}
