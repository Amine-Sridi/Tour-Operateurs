package tn.enit.touroperateur.paiement.idempotence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/** One row per write already applied. The primary key is the caller's Idempotency-Key. */
@Entity
@Table(name = "requetes_traitees")
public class RequeteTraitee implements Persistable<String> {

    @Id
    @Column(length = 100)
    private String cle;

    @Column(nullable = false, length = 150)
    private String operation;

    @Column(name = "traitee_le", nullable = false)
    private Instant traiteeLe = Instant.now();

    protected RequeteTraitee() {
    }

    public RequeteTraitee(String cle, String operation) {
        this.cle = cle;
        this.operation = operation;
    }

    public String getOperation() {
        return operation;
    }

    @Override
    public String getId() {
        return cle;
    }

    /** Always INSERT, never merge: two requests with the same key must collide on the primary key. */
    @Override
    public boolean isNew() {
        return true;
    }
}
