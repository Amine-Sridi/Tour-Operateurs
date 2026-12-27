package tn.enit.touroperateur.paiement.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.paiement.entity.Compte;

public interface CompteRepository extends JpaRepository<Compte, Long> {

    Optional<Compte> findByNumero(String numero);
    boolean existsByNumero(String numero);
}
