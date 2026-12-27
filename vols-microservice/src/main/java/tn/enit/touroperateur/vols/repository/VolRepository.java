package tn.enit.touroperateur.vols.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.vols.entity.Vol;

import java.util.List;
import java.util.Optional;

public interface VolRepository extends JpaRepository<Vol, Long> {
    Optional<Vol> findByNumero(String numero);
    boolean existsByNumero(String numero);
    List<Vol> findByNombreSiegesDisponiblesGreaterThanEqual(int sieges);
}
