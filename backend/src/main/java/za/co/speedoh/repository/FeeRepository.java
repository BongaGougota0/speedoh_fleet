package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Fee;

import java.util.Optional;

@Repository
public interface FeeRepository extends JpaRepository<Fee, Long> {

    Optional<Fee> findFirstByForAdminTrueAndActiveTrueAndDeletedAtIsNullOrderByIdAsc();
}
