package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.CarModel;

import java.util.List;

@Repository
public interface CarModelRepository extends JpaRepository<CarModel, Long> {

    @Query("""
            select cm from CarModel cm
            join fetch cm.carMake
            order by cm.name asc, cm.id asc
            """)
    List<CarModel> findAllWithMakeOrderedByName();
}
