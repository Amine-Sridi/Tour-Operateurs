package tn.enit.touroperateur.paiement.idempotence;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tn.enit.touroperateur.paiement.exception.IdempotencyKeyReusedException;

/** Makes a write safe to retry. Must run in the same transaction as the write itself. */
@Component
public class Idempotence {

    private final RequeteTraiteeRepository repository;

    public Idempotence(RequeteTraiteeRepository repository) {
        this.repository = repository;
    }

    /** True when this key was already applied: the caller must then change nothing. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean dejaTraitee(String cle, String operation) {
        if (cle == null) {
            return false;
        }
        return repository.findById(cle).map(r -> {
            if (!r.getOperation().equals(operation)) {
                throw new IdempotencyKeyReusedException(cle);
            }
            return true;
        }).orElse(false);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enregistrer(String cle, String operation) {
        if (cle != null) {
            repository.saveAndFlush(new RequeteTraitee(cle, operation));
        }
    }
}
