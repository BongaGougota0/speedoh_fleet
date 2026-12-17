package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.DeliveryZonePoint;

@Repository
public interface DeliveryZonePointRepository extends JpaRepository<DeliveryZonePoint, Long> {
}
