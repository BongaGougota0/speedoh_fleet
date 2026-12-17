package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.FleetVehicle;
import za.co.speedoh.entity.FleetVehicleId;

@Repository
public interface FleetVehicleRepository extends JpaRepository<FleetVehicle, FleetVehicleId> {
}
