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
@Table(name = "payment_methods")
public class PaymentMethod extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 191)
    private String name;

    @Column(name = "slug", length = 191)
    private String slug;

    @Column(name = "instruction")
    private String instruction;

    @Column(name = "secret_key", length = 191)
    private String secretKey;

    @Column(name = "public_key", length = 191)
    private String publicKey;

    @Column(name = "hash_key", length = 191)
    private String hashKey;

    @Column(name = "webhook_hash", length = 191)
    private String webhookHash;

    @Column(name = "class", length = 191)
    private String paymentClass;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "is_cash", nullable = false)
    private boolean cash;

    @Column(name = "use_taxi", nullable = false)
    private boolean useTaxi;

    @Column(name = "use_wallet", nullable = false)
    private boolean useWallet;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;
}
