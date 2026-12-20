package com.clipbridge.sync.clip;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.clipbridge.sync.clip.dto.ClipContentType;
import com.clipbridge.sync.clip.dto.ClipCreatedEvent;
import com.clipbridge.sync.clip.dto.ClipPushMessage;
import com.clipbridge.sync.clip.dto.ClipPushResponse;
import com.clipbridge.sync.clip.dto.ClipUploadResponse;
import com.clipbridge.sync.clip.dto.InternalMediaResponse;
import com.clipbridge.sync.clip.dto.PushClipRequest;
import com.clipbridge.sync.common.ForbiddenException;
import com.clipbridge.sync.common.PayloadTooLargeException;
import com.clipbridge.sync.device.DeviceType;
import com.clipbridge.sync.device.RegisteredDevice;
import com.clipbridge.sync.device.RegisteredDeviceRepository;
import com.clipbridge.sync.security.ClipBridgePrincipal;
import com.clipbridge.sync.security.DeviceRevocationStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ClipIngestServiceTest {

    private static final byte[] VALID_PNG = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01};

    @Mock
    private RegisteredDeviceRepository deviceRepository;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private DeviceRevocationStore revocationStore;
    @Mock
    private OfflineQueueService offlineQueueService;
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private VaultMediaClient vaultMediaClient;
    @Mock
    private VaultEventClient vaultEventClient;

    private ClipIngestService service;
    private ClipBridgePrincipal principal;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new ClipIngestService(
                deviceRepository,
                redisTemplate,
                revocationStore,
                offlineQueueService,
                messagingTemplate,
                vaultMediaClient,
                vaultEventClient,
                Executors.newVirtualThreadPerTaskExecutor(),
                Duration.ofMillis(10)
        );
        principal = new ClipBridgePrincipal(42L, "alice@example.com", "dev-phone", "WEB_PWA", "DEVICE");
    }

    @Test
    void pushClipFansOutOnlineAndOfflineAndPostsEventOffRequestThread() {
        RegisteredDevice phone = RegisteredDevice.builder()
                .deviceUuid("dev-phone").userId(42L).deviceName("Phone").deviceType(DeviceType.WEB_PWA).build();
        RegisteredDevice laptop = RegisteredDevice.builder()
                .deviceUuid("dev-laptop").userId(42L).deviceName("Laptop").deviceType(DeviceType.DESKTOP_AGENT).build();
        RegisteredDevice tablet = RegisteredDevice.builder()
                .deviceUuid("dev-tablet").userId(42L).deviceName("Tablet").deviceType(DeviceType.WEB_PWA).build();

        when(valueOps.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(5)))).thenReturn(true);
        when(deviceRepository.findAllByUserIdOrderByCreatedAtDesc(42L)).thenReturn(List.of(phone, laptop, tablet));
        when(revocationStore.isOnline("dev-laptop")).thenReturn(true);
        when(revocationStore.isOnline("dev-tablet")).thenReturn(false);

        long callerThreadId = Thread.currentThread().threadId();
        AtomicBoolean ranOffRequestThread = new AtomicBoolean(false);
        doAnswer(inv -> {
            ranOffRequestThread.set(Thread.currentThread().threadId() != callerThreadId && Thread.currentThread().isVirtual());
            return null;
        }).when(vaultEventClient).postEvent(any(ClipCreatedEvent.class));

        ClipPushResponse res = service.pushClip(principal, new PushClipRequest("https://linkedin.com/jobs/1", null, null));

        assertNotNull(res.clipUuid());
        assertFalse(res.deduplicated());

        ArgumentCaptor<ClipPushMessage> msgCaptor = ArgumentCaptor.forClass(ClipPushMessage.class);
        verify(messagingTemplate).convertAndSendToUser(eq("dev-laptop"), eq("/queue/clips"), msgCaptor.capture());
        assertEquals(ClipContentType.URL, msgCaptor.getValue().contentType());
        assertEquals("Phone", msgCaptor.getValue().sourceDeviceName());

        verify(messagingTemplate, never()).convertAndSendToUser(eq("dev-phone"), anyString(), any());
        verify(offlineQueueService).enqueue(eq("dev-tablet"), any(ClipPushMessage.class));

        ArgumentCaptor<ClipCreatedEvent> eventCaptor = ArgumentCaptor.forClass(ClipCreatedEvent.class);
        verify(vaultEventClient, timeout(2000).times(1)).postEvent(eventCaptor.capture());
        assertEquals(res.clipUuid(), eventCaptor.getValue().clipUuid());
        assertEquals(42L, eventCaptor.getValue().userId());
        assertTrue(ranOffRequestThread.get());
    }

    @Test
    void pushClipSuppressesDuplicatesWithinFiveSecondsAndRejectsOver100Kb() {
        when(valueOps.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(5)))).thenReturn(false);

        ClipPushResponse dup = service.pushClip(principal, new PushClipRequest("hello", null, null));
        assertTrue(dup.deduplicated());
        assertNull(dup.clipUuid());
        verifyNoInteractions(messagingTemplate, offlineQueueService, vaultEventClient);

        String oversized = "a".repeat(ClipIngestService.MAX_TEXT_BYTES + 1);
        assertThrows(PayloadTooLargeException.class,
                () -> service.pushClip(principal, new PushClipRequest(oversized, null, null)));
    }

    @Test
    void pushClipRejectsCrossUserTargetDevice() {
        RegisteredDevice otherUserDevice = RegisteredDevice.builder()
                .deviceUuid("dev-stranger").userId(999L).deviceName("Other").deviceType(DeviceType.WEB_PWA).build();
        when(deviceRepository.findByDeviceUuid("dev-stranger")).thenReturn(Optional.of(otherUserDevice));

        assertThrows(ForbiddenException.class,
                () -> service.pushClip(principal, new PushClipRequest("hi", null, "dev-stranger")));
    }

    @Test
    void uploadScreenshotPersistsMediaAndSkipsEventEndpoint() {
        MockMultipartFile png = new MockMultipartFile("file", "snap.png", "image/png", VALID_PNG);
        when(valueOps.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(5)))).thenReturn(true);
        when(vaultMediaClient.uploadMedia(any(UUID.class), eq(42L), eq("dev-phone"), eq(null), anyString(), eq(png)))
                .thenAnswer(inv -> new InternalMediaResponse(
                        inv.getArgument(0),
                        "/api/v1/clips/" + inv.getArgument(0) + "/image",
                        "image/png",
                        VALID_PNG.length
                ));
        when(deviceRepository.findAllByUserIdOrderByCreatedAtDesc(42L)).thenReturn(List.of());

        ClipUploadResponse res = service.uploadScreenshot(principal, png, null);

        assertFalse(res.deduplicated());
        assertTrue(res.imageUrl().endsWith("/image"));
        verifyNoInteractions(vaultEventClient);
    }

    @Test
    void retriesTwiceLogsErrorWithoutClipTextAndCompletesDeliveryWhenEventPostFails() throws InterruptedException {
        RegisteredDevice laptop = RegisteredDevice.builder()
                .deviceUuid("dev-laptop").userId(42L).deviceName("Laptop").deviceType(DeviceType.DESKTOP_AGENT).build();
        when(valueOps.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(5)))).thenReturn(true);
        when(deviceRepository.findAllByUserIdOrderByCreatedAtDesc(42L)).thenReturn(List.of(laptop));
        when(revocationStore.isOnline("dev-laptop")).thenReturn(true);
        doThrow(new RuntimeException("Vault unavailable"))
                .when(vaultEventClient).postEvent(any(ClipCreatedEvent.class));

        Logger logger = (Logger) LoggerFactory.getLogger(ClipIngestService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            String sensitivePayload = "do-not-log-this-clip-body";
            ClipPushResponse res = service.pushClip(principal, new PushClipRequest(sensitivePayload, null, null));

            assertNotNull(res.clipUuid());
            assertFalse(res.deduplicated());
            verify(messagingTemplate).convertAndSendToUser(eq("dev-laptop"), eq("/queue/clips"), any(ClipPushMessage.class));
            verify(vaultEventClient, timeout(2000).times(3)).postEvent(any(ClipCreatedEvent.class));

            List<ILoggingEvent> errors = awaitErrorLogs(appender);
            assertEquals(1, errors.size());
            String message = errors.get(0).getFormattedMessage();
            assertTrue(message.contains(res.clipUuid().toString()));
            assertTrue(message.contains(VaultEventClient.INTERNAL_EVENTS_PATH));
            assertFalse(message.contains(sensitivePayload));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void succeedsAfterTransientFailureWithinRetryBudgetWithoutErrorLog() throws InterruptedException {
        RegisteredDevice laptop = RegisteredDevice.builder()
                .deviceUuid("dev-laptop").userId(42L).deviceName("Laptop").deviceType(DeviceType.DESKTOP_AGENT).build();
        when(valueOps.setIfAbsent(anyString(), eq("1"), eq(Duration.ofSeconds(5)))).thenReturn(true);
        when(deviceRepository.findAllByUserIdOrderByCreatedAtDesc(42L)).thenReturn(List.of(laptop));
        when(revocationStore.isOnline("dev-laptop")).thenReturn(true);

        AtomicInteger attempts = new AtomicInteger(0);
        doAnswer(inv -> {
            if (attempts.incrementAndGet() < 3) {
                throw new RuntimeException("Temporary 503");
            }
            return null;
        }).when(vaultEventClient).postEvent(any(ClipCreatedEvent.class));

        Logger logger = (Logger) LoggerFactory.getLogger(ClipIngestService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            ClipPushResponse res = service.pushClip(principal, new PushClipRequest("https://spring.io", null, null));

            assertNotNull(res.clipUuid());
            assertFalse(res.deduplicated());
            verify(messagingTemplate).convertAndSendToUser(eq("dev-laptop"), eq("/queue/clips"), any(ClipPushMessage.class));
            verify(vaultEventClient, timeout(2000).times(3)).postEvent(any(ClipCreatedEvent.class));
            Thread.sleep(30);
            assertTrue(appender.list.stream().noneMatch(e -> e.getLevel() == Level.ERROR));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private List<ILoggingEvent> awaitErrorLogs(ListAppender<ILoggingEvent> appender) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline) {
            List<ILoggingEvent> errors = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.ERROR)
                    .toList();
            if (!errors.isEmpty()) {
                return errors;
            }
            Thread.sleep(10);
        }
        return appender.list.stream()
                .filter(e -> e.getLevel() == Level.ERROR)
                .toList();
    }
}
