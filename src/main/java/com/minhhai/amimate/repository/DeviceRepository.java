package com.minhhai.amimate.repository;

import com.minhhai.amimate.entity.Device;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DeviceRepository extends JpaRepository<Device, Long> {
    boolean existsByAgentId(Long agentId);

    Optional<Device> findByAgentIdAndOwner_Id(Long agentId, Long ownerId);

    List<Device> findByOwner_IdOrderByCreatedAtDesc(Long ownerId);
}
