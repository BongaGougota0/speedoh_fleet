package za.co.speedoh.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import za.co.speedoh.entity.State;

@Repository
public interface StateRepository extends JpaRepository<State, Integer> {
}
