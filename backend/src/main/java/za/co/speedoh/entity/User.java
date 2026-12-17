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
@Table(name = "users")
public class User extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "code", length = 191)
    private String code;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "email", nullable = false, length = 191)
    private String email;

    @Column(name = "phone", nullable = false, length = 191)
    private String phone;

    @Column(name = "country_code", length = 191)
    private String countryCode;

    @Column(name = "commission", precision = 8, scale = 2)
    private BigDecimal commission;

    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    @Column(name = "password", nullable = false, length = 191)
    private String password;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "is_online", nullable = false)
    private boolean online;

    @Column(name = "creator_id")
    private Long creatorId;

    @Column(name = "language", nullable = false, length = 191)
    private String language;

    @Column(name = "remember_token", length = 100)
    private String rememberToken;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
