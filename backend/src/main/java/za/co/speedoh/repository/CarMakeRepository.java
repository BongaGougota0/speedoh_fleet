package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.CarMake;

import java.util.List;

@Repository
public interface CarMakeRepository extends JpaRepository<CarMake, Long> {

    List<CarMake> findAllByOrderByNameAscIdAsc();
}
