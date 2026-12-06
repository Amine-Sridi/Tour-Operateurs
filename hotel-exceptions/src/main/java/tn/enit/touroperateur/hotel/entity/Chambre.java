package tn.enit.touroperateur.hotel.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;

/**
 * A room category (SIMPLE, DOUBLE, ...): how many people fit in one room,
 * how many rooms of this category are free, and the price of one room. No dates.
 */
@Entity
@Table(name = "chambres")
public class Chambre {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 30)
    private String type;

    @Column(nullable = false)
    private int capacite;

    @Column(name = "nombre_disponible", nullable = false)
    private int nombreDisponible;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal prix;

    /** Optimistic locking: incremented by JPA on every update. */
    @Version
    private Long version;

    /** Required by JPA. */
    protected Chambre() {
    }

    public Chambre(String type, int capacite, int nombreDisponible, BigDecimal prix) {
        this.type = type;
        this.capacite = capacite;
        this.nombreDisponible = nombreDisponible;
        this.prix = prix;
    }

    /** Takes {@code nombre} rooms out of the free stock. The caller checks the stock first. */
    public void retirerChambres(int nombre) {
        this.nombreDisponible -= nombre;
    }

    /** Puts {@code nombre} rooms back into the free stock. */
    public void ajouterChambres(int nombre) {
        this.nombreDisponible += nombre;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public int getCapacite() {
        return capacite;
    }

    public void setCapacite(int capacite) {
        this.capacite = capacite;
    }

    public int getNombreDisponible() {
        return nombreDisponible;
    }

    public void setNombreDisponible(int nombreDisponible) {
        this.nombreDisponible = nombreDisponible;
    }

    public BigDecimal getPrix() {
        return prix;
    }

    public void setPrix(BigDecimal prix) {
        this.prix = prix;
    }

    public Long getVersion() {
        return version;
    }
}
