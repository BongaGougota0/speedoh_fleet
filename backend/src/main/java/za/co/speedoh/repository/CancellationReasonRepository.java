package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.CancellationReason;

@Repository
public interface CancellationReasonRepository extends JpaRepository<CancellationReason, Long> {
}
