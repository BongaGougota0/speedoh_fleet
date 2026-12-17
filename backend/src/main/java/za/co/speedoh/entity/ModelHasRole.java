package za.co.speedoh.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "model_has_roles")
@IdClass(ModelHasRoleId.class)
public class ModelHasRole {

    public static final String USER_MODEL_TYPE = "App\\Models\\User";

    @Id
    @Column(name = "role_id", nullable = false)
    private Long roleId;

    @Id
    @Column(name = "model_id", nullable = false)
    private Long modelId;

    @Id
    @Column(name = "model_type", nullable = false, length = 191)
    private String modelType;
}
