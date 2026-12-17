package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Vehicle;

import java.util.List;
import java.util.Optional;

@Repository
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {

    boolean existsByRegNo(String regNo);

    boolean existsByRegNoAndIdNot(String regNo, Long id);

    @EntityGraph(attributePaths = {"carModel", "carModel.carMake", "driver", "packageType"})
    List<Vehicle> findAllByOrderByIdAsc();

    @EntityGraph(attributePaths = {"carModel", "carModel.carMake", "driver", "packageType"})
    @Query("select v from Vehicle v where v.id = :id")
    Optional<Vehicle> findDetailedById(@Param("id") Long id);
}
