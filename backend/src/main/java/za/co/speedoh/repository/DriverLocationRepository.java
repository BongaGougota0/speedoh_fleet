package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.DriverLocation;

@Repository
public interface DriverLocationRepository extends JpaRepository<DriverLocation, Long> {
}
