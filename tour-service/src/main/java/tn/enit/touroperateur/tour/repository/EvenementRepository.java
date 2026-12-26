package tn.enit.touroperateur.tour.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import tn.enit.touroperateur.tour.entity.EvenementSaga;

import java.util.List;

public interface EvenementRepository extends JpaRepository<EvenementSaga, Long> {
    List<EvenementSaga> findByReservationIdOrderById(String reservationId);
}
