package tn.enit.touroperateur.hotel.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.hotel.entity.Chambre;

import java.util.List;
import java.util.Optional;

/** Spring Data derives every query below from the method name. */
public interface ChambreRepository extends JpaRepository<Chambre, Long> {

    Optional<Chambre> findByType(String type);

    /** Categories that hold at least {@code capacite} people per room. */
    List<Chambre> findByCapaciteGreaterThanEqual(int capacite);

    /** Is the type already used (create)? */
    boolean existsByType(String type);

    /** Is the type already used by another row than {@code id} (update)? */
    boolean existsByTypeAndIdNot(String type, Long id);
}
