package com.slowdns.connect;

import org.junit.Test;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class DownloadBufferTest {
    @Test public void queuedBytesSurviveProducerReuseAndRemoteEof() throws Exception {
        Semaphore budget = new Semaphore(16);
        try (DownloadBuffer buffer = new DownloadBuffer(16, budget, () -> fail("Unexpected overflow"))) {
            OutputStream sink = buffer.sink();
            byte[] reused = {1, 2, 3};
            sink.write(reused);
            reused[0] = 4;
            sink.write(reused);
            sink.close();
            assertArrayEquals(new byte[] {1, 2, 3, 4, 2, 3}, buffer.readAllBytes());
            assertEquals(16, budget.availablePermits());
        }
    }

    @Test public void blockedFlowFailsFastAndReleasesBudgetForOtherFlows() throws Exception {
        Semaphore budget = new Semaphore(8);
        AtomicInteger resets = new AtomicInteger();
        try (DownloadBuffer stalled = new DownloadBuffer(4, budget, resets::incrementAndGet);
             DownloadBuffer healthy = new DownloadBuffer(4, budget, () -> fail("Healthy flow stalled"))) {
            stalled.sink().write(new byte[] {1, 2, 3, 4});
            long start = System.nanoTime();
            assertThrows(IOException.class, () -> stalled.sink().write(5));
            assertTrue("SSH receiver must not block", System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1));
            assertEquals(1, resets.get());
            assertEquals(8, budget.availablePermits());
            healthy.sink().write(new byte[] {6, 7});
            healthy.sink().close();
            assertArrayEquals(new byte[] {6, 7}, healthy.readAllBytes());
        }
    }

    @Test public void globalBudgetRemainsBoundedAndCloseReleasesUnreadBytes() throws Exception {
        Semaphore budget = new Semaphore(4);
        try (DownloadBuffer first = new DownloadBuffer(8, budget, () -> {});
             DownloadBuffer second = new DownloadBuffer(8, budget, () -> {})) {
            first.sink().write(new byte[] {1, 2, 3, 4});
            assertThrows(IOException.class, () -> second.sink().write(5));
            assertEquals(0, budget.availablePermits());
            assertEquals(1, first.read());
            assertEquals(1, budget.availablePermits());
        }
        assertEquals(4, budget.availablePermits());
    }

    @Test public void closingBufferWakesWaitingConsumer() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try (DownloadBuffer buffer = new DownloadBuffer(8, new Semaphore(8), () -> {})) {
            Future<?> read = worker.submit(() -> assertThrows(IOException.class, () -> buffer.read()));
            buffer.close();
            read.get(2, TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
    }
}
