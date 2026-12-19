package za.co.speedoh.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.User;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    boolean existsByCode(String code);

    boolean existsByEmailAndIdNot(String email, Long id);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    boolean existsByCodeAndIdNot(String code, Long id);

    Optional<User> findByEmailIgnoreCase(String email);

    @Query("""
            select u from User u
            where u.id in (
                select mhr.modelId from ModelHasRole mhr
                where mhr.roleId = :roleId and mhr.modelType = :modelType
            )
            order by u.id asc
            """)
    List<User> findAllByRoleIdAndModelType(@Param("roleId") Long roleId,
                                           @Param("modelType") String modelType);

    @Query("""
            select u from User u
            where u.id = :userId
              and u.id in (
                  select mhr.modelId from ModelHasRole mhr
                  where mhr.roleId = :roleId and mhr.modelType = :modelType
              )
            """)
    Optional<User> findByIdAndRoleIdAndModelType(@Param("userId") Long userId,
                                                 @Param("roleId") Long roleId,
                                                 @Param("modelType") String modelType);

    @Query("""
            select u from User u
            where u.active = true
              and u.deletedAt is null
              and u.id in (
                  select mhr.modelId from ModelHasRole mhr
                  where mhr.roleId = :roleId and mhr.modelType = :modelType
              )
            order by u.id asc
            """)
    List<User> findActiveByRoleIdAndModelType(@Param("roleId") Long roleId,
                                              @Param("modelType") String modelType,
                                              Pageable pageable);
}
