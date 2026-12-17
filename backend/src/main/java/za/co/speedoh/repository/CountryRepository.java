package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Country;

@Repository
public interface CountryRepository extends JpaRepository<Country, Integer> {
}
