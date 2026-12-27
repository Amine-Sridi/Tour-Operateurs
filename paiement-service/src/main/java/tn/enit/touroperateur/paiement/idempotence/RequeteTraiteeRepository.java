package tn.enit.touroperateur.paiement.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequeteTraiteeRepository extends JpaRepository<RequeteTraitee, String> {
}
