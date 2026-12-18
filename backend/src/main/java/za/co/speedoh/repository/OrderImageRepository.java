package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.OrderImage;

import java.util.Collection;
import java.util.List;

@Repository
public interface OrderImageRepository extends JpaRepository<OrderImage, Long> {

    List<OrderImage> findByOrderIdOrderByIdAsc(Long orderId);

    List<OrderImage> findByOrderIdInOrderByIdAsc(Collection<Long> orderIds);
}
