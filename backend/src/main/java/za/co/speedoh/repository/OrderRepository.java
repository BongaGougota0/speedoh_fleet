package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderPaymentStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long>, JpaSpecificationExecutor<Order> {

    @EntityGraph(attributePaths = {"user", "driver", "packageType", "paymentMethod"})
    @Query("select o from Order o where o.id = :id and o.deletedAt is null")
    Optional<Order> findDetailedById(@Param("id") Long id);

    @Query(value = "SELECT nextval('order_code_seq')", nativeQuery = true)
    Long nextOrderCodeValue();

    @EntityGraph(attributePaths = {"packageType"})
    @Query("""
            select o from Order o
            where o.user.id = :userId
              and o.deletedAt is null
            order by o.createdAt desc, o.id desc
            """)
    List<Order> findClientOrders(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {"user", "packageType", "paymentMethod"})
    @Query("""
            select o from Order o
            where o.id = :id
              and o.user.id = :userId
              and o.deletedAt is null
            """)
    Optional<Order> findDetailedByIdAndUserId(@Param("id") Long id,
                                              @Param("userId") Long userId);

    @EntityGraph(attributePaths = {"user", "driver", "packageType", "paymentMethod"})
    @Query("""
            select o from Order o
            where o.driver.id = :driverId
              and o.deletedAt is null
              and o.paymentStatus <> :cancelledStatus
            """)
    List<Order> findDriverOrders(@Param("driverId") Long driverId,
                                 @Param("cancelledStatus") OrderPaymentStatus cancelledStatus);

    @EntityGraph(attributePaths = {"user", "driver", "packageType", "paymentMethod"})
    @Query("""
            select o from Order o
            where o.id = :id
              and o.driver.id = :driverId
              and o.deletedAt is null
            """)
    Optional<Order> findDetailedByIdAndDriverId(@Param("id") Long id,
                                                @Param("driverId") Long driverId);

    @EntityGraph(attributePaths = {"driver"})
    @Query("select o from Order o where o.id in :ids and o.deletedAt is null")
    List<Order> findAllWithDriverByIdIn(@Param("ids") Collection<Long> ids);
}
