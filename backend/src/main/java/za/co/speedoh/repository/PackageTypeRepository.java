package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.PackageType;

import java.util.List;
import java.util.Optional;

@Repository
public interface PackageTypeRepository extends JpaRepository<PackageType, Long> {

    @Query("""
            select pt from PackageType pt
            where pt.active = true
              and pt.deletedAt is null
            order by pt.inOrder asc, pt.id asc
            """)
    List<PackageType> findAllActiveOrdered();

    Optional<PackageType> findByIdAndActiveTrueAndDeletedAtIsNull(Long id);
}
