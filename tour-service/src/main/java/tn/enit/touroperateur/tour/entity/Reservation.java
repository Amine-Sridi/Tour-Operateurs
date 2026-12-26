package tn.enit.touroperateur.tour.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Une réservation de tour et l'état de sa saga. */
@Entity
@Table(name = "reservations",
        uniqueConstraints = @UniqueConstraint(name = "uk_idempotence", columnNames = {"proprietaire", "cle_idempotence"}),
        indexes = @Index(name = "ix_reservation_statut", columnList = "statut"))
public class Reservation {

    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, length = 50)
    private String proprietaire;

    @Column(name = "cle_idempotence", length = 80)
    private String cleIdempotence;

    @Column(nullable = false, length = 200)
    private String empreinte;

    // ---------- demande ----------
    @Column(nullable = false, length = 20)
    private String compte;
    @Column(nullable = false, length = 10)
    private String vol;
    @Column(name = "nombre_sieges", nullable = false)
    private int nombreSieges;
    @Column(name = "chambre_id", nullable = false)
    private long chambreId;
    @Column(name = "nombre_chambres", nullable = false)
    private int nombreChambres;
    @Column(name = "nombre_personnes", nullable = false)
    private int nombrePersonnes;

    /** Prix figé par l'orchestrateur, à partir des prix des participants (jamais fourni par le client). */
    @Column(name = "montant_total", precision = 12, scale = 2)
    private BigDecimal montantTotal;

    // ---------- état de la saga ----------
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private StatutReservation statut = StatutReservation.EN_COURS;

    /** État final visé par la compensation en cours. */
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private StatutReservation issue;

    @Column(name = "code_erreur", length = 50)
    private String codeErreur;
    @Column(name = "message_erreur", length = 500)
    private String messageErreur;

    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    @OrderBy("id")
    private List<EtapeSaga> etapes = new ArrayList<>();

    // ---------- suivi et reprise ----------
    @Column(name = "correlation_id", length = 64)
    private String correlationId;
    @Column(name = "cree_le", nullable = false)
    private Instant creeLe = Instant.now();
    @Column(name = "maj_le", nullable = false)
    private Instant majLe = Instant.now();

    /** Exécution qui fait avancer la saga en ce moment, et jusqu'à quand elle en a l'exclusivité. */
    @Column(length = 36)
    private String detenteur;
    @Column(name = "verrou_jusqua")
    private Instant verrouJusqua;
    @Column(name = "prochaine_reprise")
    private Instant prochaineReprise;
    @Column(nullable = false)
    private int reprises;

    @Version
    private Long version;

    protected Reservation() {}

    public Reservation(String proprietaire, String cleIdempotence, String empreinte, String compte, String vol,
                       int nombreSieges, long chambreId, int nombreChambres, int nombrePersonnes, String correlationId) {
        this.id = UUID.randomUUID().toString();
        this.proprietaire = proprietaire;
        this.cleIdempotence = cleIdempotence;
        this.empreinte = empreinte;
        this.compte = compte;
        this.vol = vol;
        this.nombreSieges = nombreSieges;
        this.chambreId = chambreId;
        this.nombreChambres = nombreChambres;
        this.nombrePersonnes = nombrePersonnes;
        this.correlationId = correlationId;
        for (TypeEtape type : TypeEtape.values()) {
            etapes.add(new EtapeSaga(this, type));
        }
    }

    public EtapeSaga etape(TypeEtape type) {
        return etapes.stream().filter(e -> e.getType() == type).findFirst().orElseThrow();
    }

    /** Clé envoyée au participant : stable d'une tentative à l'autre, différente pour chaque action. */
    public String cle(TypeEtape type, String action) {
        return id + ":" + type.name().toLowerCase() + ":" + action;
    }

    public String getId() { return id; }
    public String getProprietaire() { return proprietaire; }
    public String getCleIdempotence() { return cleIdempotence; }
    public String getEmpreinte() { return empreinte; }
    public String getCompte() { return compte; }
    public String getVol() { return vol; }
    public int getNombreSieges() { return nombreSieges; }
    public long getChambreId() { return chambreId; }
    public int getNombreChambres() { return nombreChambres; }
    public int getNombrePersonnes() { return nombrePersonnes; }
    public BigDecimal getMontantTotal() { return montantTotal; }
    public void setMontantTotal(BigDecimal montantTotal) { this.montantTotal = montantTotal; }
    public StatutReservation getStatut() { return statut; }
    public void setStatut(StatutReservation statut) { this.statut = statut; }
    public StatutReservation getIssue() { return issue; }
    public void setIssue(StatutReservation issue) { this.issue = issue; }
    public String getCodeErreur() { return codeErreur; }
    public String getMessageErreur() { return messageErreur; }
    public void setErreur(String code, String message) {
        this.codeErreur = code;
        this.messageErreur = message == null || message.length() <= 500 ? message : message.substring(0, 500);
    }
    public List<EtapeSaga> getEtapes() { return etapes; }
    public String getCorrelationId() { return correlationId; }
    public Instant getCreeLe() { return creeLe; }
    public Instant getMajLe() { return majLe; }
    public void setMajLe(Instant majLe) { this.majLe = majLe; }
    public String getDetenteur() { return detenteur; }
    public void setDetenteur(String detenteur) { this.detenteur = detenteur; }
    public Instant getVerrouJusqua() { return verrouJusqua; }
    public void setVerrouJusqua(Instant verrouJusqua) { this.verrouJusqua = verrouJusqua; }
    public Instant getProchaineReprise() { return prochaineReprise; }
    public void setProchaineReprise(Instant prochaineReprise) { this.prochaineReprise = prochaineReprise; }
    public int getReprises() { return reprises; }
    public void setReprises(int reprises) { this.reprises = reprises; }
}
