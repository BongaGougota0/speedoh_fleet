package za.co.speedoh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "delivery_zones")
public class DeliveryZone extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "latitude", length = 191)
    private String latitude;

    @Column(name = "longitude", length = 191)
    private String longitude;

    @Column(name = "radius")
    private Double radius;

    @Column(name = "is_active", nullable = false)
    private boolean active;
}
