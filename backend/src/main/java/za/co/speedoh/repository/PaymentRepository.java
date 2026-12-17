package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Payment;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
}
