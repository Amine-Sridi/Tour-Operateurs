package tn.enit.touroperateur.hotel.dto;

/** Body of POST /chambres/{id}/reserver. {@code nombrePersonnes} is optional. */
public record ReservationChambreRequest(Integer nombreChambres, Integer nombrePersonnes) {}
