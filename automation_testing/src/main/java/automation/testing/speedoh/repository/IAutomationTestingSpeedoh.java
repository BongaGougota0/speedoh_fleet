package automation.testing.speedoh.repository;

import automation.testing.speedoh.models.AutomationTestingSpeedoh;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Repository
public interface IAutomationTestingSpeedoh extends JpaRepository<AutomationTestingSpeedoh, Long> {

    Optional<AutomationTestingSpeedoh> findByName(String name);

    Optional<AutomationTestingSpeedoh> findByClazzJndi(String clazzJndi);

    Optional<AutomationTestingSpeedoh> findByClazzJndiAndStatus(String clazzJndi, String status);

    boolean existsByName(String name);

    boolean existsByClazzJndi(String clazzJndi);

    Page<AutomationTestingSpeedoh> findAllByOrderByIdAsc(Pageable pageable);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update AutomationTestingSpeedoh j
               set j.status = :newStatus
             where j.id = :id
               and j.status = :expectedStatus
            """)
    int transitionStatus(@Param("id") Long id,
                         @Param("expectedStatus") String expectedStatus,
                         @Param("newStatus") String newStatus);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AutomationTestingSpeedoh j set j.status = :status where j.id = :id")
    int updateStatus(@Param("id") Long id,
                     @Param("status") String status);

}
