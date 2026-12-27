package tn.enit.touroperateur.vols.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;

@Entity
@Table(name = "vols")
public class Vol {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 10)
    private String numero;

    @Column(name = "nombre_sieges_disponibles", nullable = false)
    private int nombreSiegesDisponibles;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal prix;

    /** Optimistic locking: two simultaneous bookings cannot both use the last seat. */
    @Version
    private Long version;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getNumero() { return numero; }
    public void setNumero(String numero) { this.numero = numero; }
    public int getNombreSiegesDisponibles() { return nombreSiegesDisponibles; }
    public void setNombreSiegesDisponibles(int n) { this.nombreSiegesDisponibles = n; }
    public BigDecimal getPrix() { return prix; }
    public void setPrix(BigDecimal prix) { this.prix = prix; }
}
