package za.co.speedoh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "fees")
public class Fee extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "value", nullable = false, precision = 8, scale = 2)
    private BigDecimal value;

    @Column(name = "percentage", nullable = false)
    private boolean percentage;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "for_admin", nullable = false)
    private boolean forAdmin;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
