package tn.enit.touroperateur.hotel.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.hotel.entity.Chambre;

import java.util.List;
import java.util.Optional;

public interface ChambreRepository extends JpaRepository<Chambre, Long> {

    Optional<Chambre> findByType(String type);

    List<Chambre> findByCapaciteGreaterThanEqual(int capacite);

    boolean existsByType(String type);

    boolean existsByTypeAndIdNot(String type, Long id);
}
