package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.Role;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoleRepository extends JpaRepository<Role, Long> {

    Optional<Role> findByNameAndGuardName(String name, String guardName);

    @Query("""
            select r.name
            from Role r
            where r.id in (
                select mhr.roleId
                from ModelHasRole mhr
                where mhr.modelId = :modelId
                  and mhr.modelType = :modelType
            )
            order by r.id asc
            """)
    List<String> findRoleNamesByModelIdAndModelType(@Param("modelId") Long modelId,
                                                    @Param("modelType") String modelType);
}
