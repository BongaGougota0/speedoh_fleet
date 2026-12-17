package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Fleet;

@Repository
public interface FleetRepository extends JpaRepository<Fleet, Long> {
}
