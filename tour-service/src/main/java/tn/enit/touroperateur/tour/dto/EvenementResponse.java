package tn.enit.touroperateur.tour.dto;

import java.time.Instant;

public record EvenementResponse(Instant date, String evenement, String detail) {
}
