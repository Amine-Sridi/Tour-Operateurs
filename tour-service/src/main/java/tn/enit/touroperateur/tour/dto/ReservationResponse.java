package tn.enit.touroperateur.tour.dto;

import tn.enit.touroperateur.tour.entity.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ReservationResponse(String id, StatutReservation statut, String compte, String vol, int nombreSieges,
                                  long chambreId, int nombreChambres, int nombrePersonnes, BigDecimal montantTotal,
                                  String codeErreur, String messageErreur, List<Etape> etapes,
                                  Instant creeLe, Instant majLe) {

    public record Etape(TypeEtape type, StatutEtape statut) {}

    public static ReservationResponse de(Reservation r) {
        return new ReservationResponse(r.getId(), r.getStatut(), r.getCompte(), r.getVol(), r.getNombreSieges(),
                r.getChambreId(), r.getNombreChambres(), r.getNombrePersonnes(), r.getMontantTotal(),
                r.getCodeErreur(), r.getMessageErreur(),
                r.getEtapes().stream().map(e -> new Etape(e.getType(), e.getStatut())).toList(),
                r.getCreeLe(), r.getMajLe());
    }
}
