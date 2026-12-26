package tn.enit.touroperateur.tour.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "etapes_saga")
public class EtapeSaga {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TypeEtape type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StatutEtape statut = StatutEtape.A_FAIRE;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", nullable = false)
    private Reservation reservation;

    protected EtapeSaga() {}

    EtapeSaga(Reservation reservation, TypeEtape type) {
        this.reservation = reservation;
        this.type = type;
    }

    public TypeEtape getType() { return type; }
    public StatutEtape getStatut() { return statut; }
    public void setStatut(StatutEtape statut) { this.statut = statut; }
}
