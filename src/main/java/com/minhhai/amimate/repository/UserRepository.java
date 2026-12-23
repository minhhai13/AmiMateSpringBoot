package com.minhhai.amimate.repository;
import com.minhhai.amimate.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface UserRepository extends JpaRepository<AppUser, Long> {
    Optional<AppUser> findByEmail(String email);
    boolean existsByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from AppUser u where u.id = :id")
    Optional<AppUser> findByIdForUpdate(@Param("id") long id);

    /** Đổi mật khẩu, làm mọi JWT đã phát hết hiệu lực và mở khóa các thao tác quan trọng. */
    @Transactional
    @Modifying
    @Query("""
            update AppUser u set u.passwordHash = :hash, u.tokenVersion = u.tokenVersion + 1,
                   u.wrongPasswordCount = 0, u.passwordLockedUntil = null
            where u.email = :email""")
    int resetPassword(@Param("email") String email, @Param("hash") String hash);

    /**
     * Đổi mật khẩu khi biết mật khẩu cũ. Không mở khóa các thao tác quan trọng: chỉ email mới mở được.
     *
     * @return 0 khi mật khẩu vừa được đổi ở nơi khác
     */
    @Transactional
    @Modifying
    @Query("""
            update AppUser u set u.passwordHash = :hash, u.tokenVersion = u.tokenVersion + 1
            where u.id = :id and u.tokenVersion = :version""")
    int changePassword(@Param("id") long id, @Param("version") int version, @Param("hash") String hash);

    @Query("select u.tokenVersion from AppUser u where u.id = :id")
    Optional<Integer> findTokenVersion(@Param("id") long id);
}