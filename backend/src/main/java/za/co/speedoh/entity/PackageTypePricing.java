package za.co.speedoh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "package_type_pricings")
public class PackageTypePricing extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "delivery_zone_id", nullable = false)
    private DeliveryZone deliveryZone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "package_type_id", nullable = false)
    private PackageType packageType;

    @Column(name = "max_booking_days", nullable = false)
    private Integer maxBookingDays;

    @Column(name = "size_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal sizePrice;

    @Column(name = "price_per_kg", nullable = false)
    private boolean pricePerKg;

    @Column(name = "distance_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal distancePrice;

    @Column(name = "base_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal basePrice;

    @Column(name = "multiple_stop_fee", nullable = false, precision = 8, scale = 2)
    private BigDecimal multipleStopFee;

    @Column(name = "price_per_km", nullable = false)
    private boolean pricePerKm;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "field_required", nullable = false)
    private boolean fieldRequired;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
