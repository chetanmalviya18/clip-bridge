package com.clipbridge.sync.device;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for paired ClipBridge devices.
 */
public interface RegisteredDeviceRepository extends JpaRepository<RegisteredDevice, Long> {

    Optional<RegisteredDevice> findByDeviceUuid(String deviceUuid);

    List<RegisteredDevice> findAllByUserIdOrderByCreatedAtDesc(Long userId);

    @Modifying
    @Transactional
    @Query("UPDATE RegisteredDevice d SET d.lastSeenAt = :timestamp WHERE d.deviceUuid = :deviceUuid")
    int updateLastSeenAt(@Param("deviceUuid") String deviceUuid, @Param("timestamp") Instant timestamp);
}
