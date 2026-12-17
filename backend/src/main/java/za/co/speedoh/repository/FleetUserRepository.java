package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.FleetUser;
import za.co.speedoh.entity.FleetUserId;

@Repository
public interface FleetUserRepository extends JpaRepository<FleetUser, FleetUserId> {
}
