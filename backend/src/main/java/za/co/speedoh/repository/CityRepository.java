package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.City;

@Repository
public interface CityRepository extends JpaRepository<City, Integer> {
}
