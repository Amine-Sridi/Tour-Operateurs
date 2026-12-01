package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

/** Body of POST and PUT /chambres. */
public record ChambreRequest(String type, Integer capacite, Integer nombreDisponible, BigDecimal prix) {}
