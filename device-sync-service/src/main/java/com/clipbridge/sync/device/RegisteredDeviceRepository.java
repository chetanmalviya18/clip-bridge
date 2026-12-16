package com.clipbridge.sync.device;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for paired ClipBridge devices.
 */
public interface RegisteredDeviceRepository extends JpaRepository<RegisteredDevice, Long> {

    Optional<RegisteredDevice> findByDeviceUuid(String deviceUuid);

    List<RegisteredDevice> findAllByUserIdOrderByCreatedAtDesc(Long userId);
}
