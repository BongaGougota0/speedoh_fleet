package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.PackageTypePricing;

import java.util.Optional;

@Repository
public interface PackageTypePricingRepository extends JpaRepository<PackageTypePricing, Long> {

    Optional<PackageTypePricing> findFirstByDeliveryZone_IdAndPackageType_IdAndActiveTrueAndDeletedAtIsNullOrderByIdAsc(
            Long deliveryZoneId,
            Long packageTypeId);
}
