package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.OrderStop;

@Repository
public interface OrderStopRepository extends JpaRepository<OrderStop, Long> {
}
