package com.minhhai.amimate.repository;

import com.minhhai.amimate.entity.Device;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    boolean existsByAgentId(Long agentId);

    boolean existsByMac(String mac);

    /** Khóa dòng, để hai lần kết nối đầu tiên cùng lúc chỉ ghi được một mã firmware. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.mac = :mac")
    Optional<Device> findByMacForUpdate(@Param("mac") String mac);

    Optional<Device> findByAgentIdAndOwner_Id(Long agentId, Long ownerId);

    /** Khóa dòng đến hết transaction, để claim và unclaim trên cùng robot chạy lần lượt. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.agentId = :agentId")
    Optional<Device> findByAgentIdForUpdate(@Param("agentId") Long agentId);

    List<Device> findByOwner_IdOrderByCreatedAtDesc(Long ownerId);

    List<Device> findByOwner_IdOrderById(Long ownerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Device d where d.owner.id = :ownerId order by d.id")
    List<Device> findOwnedForUpdate(@Param("ownerId") Long ownerId);
}
