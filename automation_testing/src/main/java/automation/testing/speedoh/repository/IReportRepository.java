package automation.testing.speedoh.repository;

import automation.testing.speedoh.models.Report;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface IReportRepository extends JpaRepository<Report, String> {

    Page<Report> findAllByOrderByCreatedDescIdDesc(Pageable pageable);

    Page<Report> findByNameOrderByCreatedDescIdDesc(String name, Pageable pageable);
}
