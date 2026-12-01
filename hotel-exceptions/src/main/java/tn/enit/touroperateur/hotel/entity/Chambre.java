package tn.enit.touroperateur.hotel.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** One row = one room category (no dates). */
@Entity
@Table(name = "chambres")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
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

    @Version
    private Long version;
}
