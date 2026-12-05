package tn.enit.touroperateur.paiement.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.paiement.entity.Operation;

public interface OperationRepository extends JpaRepository<Operation, Long> {

    List<Operation> findByCompteNumeroOrderByDateOperationDescIdDesc(String numero);
}
