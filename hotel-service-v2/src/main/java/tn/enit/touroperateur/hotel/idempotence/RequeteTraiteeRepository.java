package tn.enit.touroperateur.hotel.idempotence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RequeteTraiteeRepository extends JpaRepository<RequeteTraitee, String> {
}
