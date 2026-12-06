package tn.enit.touroperateur.hotel.dto;

import java.math.BigDecimal;

/** A room category as returned by every endpoint that answers with one. */
public record ChambreResponse(Long id, String type, int capacite, int nombreDisponible, BigDecimal prix) {
}
