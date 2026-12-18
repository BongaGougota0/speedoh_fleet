package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.OrderStop;

import java.util.Collection;
import java.util.List;

@Repository
public interface OrderStopRepository extends JpaRepository<OrderStop, Long> {

    @EntityGraph(attributePaths = {"stop"})
    @Query("""
            select s from OrderStop s
            where s.order.id = :orderId
              and s.deletedAt is null
            order by s.id asc
            """)
    List<OrderStop> findByOrderId(@Param("orderId") Long orderId);

    @EntityGraph(attributePaths = {"stop"})
    @Query("""
            select s from OrderStop s
            where s.order.id in :orderIds
              and s.deletedAt is null
            order by s.id asc
            """)
    List<OrderStop> findByOrderIds(@Param("orderIds") Collection<Long> orderIds);
}
