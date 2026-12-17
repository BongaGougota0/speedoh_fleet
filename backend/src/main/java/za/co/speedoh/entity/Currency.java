package za.co.speedoh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "currencies")
public class Currency extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "code", nullable = false, length = 191)
    private String code;

    @Column(name = "symbol", nullable = false, length = 191)
    private String symbol;

    @Column(name = "country_code", length = 191)
    private String countryCode;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
