package tn.enit.touroperateur.tour.entity;

import jakarta.persistence.*;

import java.time.Instant;

/** Journal d'audit : une ligne ajoutée à chaque changement d'état, jamais modifiée. */
@Entity
@Table(name = "evenements_saga", indexes = @Index(name = "ix_evenement_reservation", columnList = "reservation_id"))
public class EvenementSaga {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "reservation_id", nullable = false, length = 36)
    private String reservationId;

    @Column(name = "survenu_le", nullable = false)
    private Instant survenuLe = Instant.now();

    @Column(nullable = false, length = 200)
    private String evenement;

    @Column(length = 500)
    private String detail;

    protected EvenementSaga() {}

    public EvenementSaga(String reservationId, String evenement, String detail) {
        this.reservationId = reservationId;
        this.evenement = evenement;
        this.detail = detail == null || detail.length() <= 500 ? detail : detail.substring(0, 500);
    }

    public Instant getSurvenuLe() { return survenuLe; }
    public String getEvenement() { return evenement; }
    public String getDetail() { return detail; }
}
