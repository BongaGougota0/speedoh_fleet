package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.ModelHasRole;
import za.co.speedoh.entity.ModelHasRoleId;

import java.util.List;

@Repository
public interface ModelHasRoleRepository extends JpaRepository<ModelHasRole, ModelHasRoleId> {

    boolean existsByRoleIdAndModelIdAndModelType(Long roleId, Long modelId, String modelType);

    List<ModelHasRole> findByRoleIdAndModelType(Long roleId, String modelType);
}
