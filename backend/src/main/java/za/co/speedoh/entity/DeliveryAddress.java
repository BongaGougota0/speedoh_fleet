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

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "delivery_addresses")
public class DeliveryAddress extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "address", nullable = false, length = 191)
    private String address;

    @Column(name = "latitude", nullable = false, length = 191)
    private String latitude;

    @Column(name = "longitude", nullable = false, length = 191)
    private String longitude;

    @Column(name = "city", length = 191)
    private String city;

    @Column(name = "state", length = 191)
    private String state;

    @Column(name = "country", length = 191)
    private String country;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
