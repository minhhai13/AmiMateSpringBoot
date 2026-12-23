package com.minhhai.amimate.repository;
import com.minhhai.amimate.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface UserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByEmail(String email);
    boolean existsByEmail(String email);

    @Query("select u.tokenVersion from AppUser u where u.id = :id")
    Optional<Integer> findTokenVersion(@Param("id") long id);
}