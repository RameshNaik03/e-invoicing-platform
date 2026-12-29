package dev.rameshnaik.einvoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class UploadGateTest {

    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final CountDownLatch slowFileMayFinish = new CountDownLatch(1);

    @AfterEach
    void stop() {
        slowFileMayFinish.countDown();
        threads.shutdownNow();
    }

    @Test
    void readsOneFileAtATime() throws Exception {
        UploadGate gate = new UploadGate();
        AtomicInteger now = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        List<Future<?>> all = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String user = "user" + i % 3;
            all.add(threads.submit(() -> gate.inTurn(user, () -> {
                most.accumulateAndGet(now.incrementAndGet(), Math::max);
                Thread.yield();
                return now.decrementAndGet();
            })));
        }
        for (Future<?> one : all) {
            one.get();
        }
        assertEquals(1, most.get());
        assertEquals(0, gate.users(), "nobody is remembered afterwards");
    }

    /** The important one: an attacker with many slow files delays someone else by one file only. */
    @Test
    void anotherUserIsNextHoweverManyFilesTheFirstOneSent() throws Exception {
        UploadGate gate = new UploadGate();
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> all = new ArrayList<>();
        all.add(startSlowFile(gate, "attacker"));
        for (int i = 0; i < 10; i++) {
            all.add(threads.submit(() -> gate.inTurn("attacker", () -> order.add("attacker"))));
        }
        Thread.sleep(300);
        all.add(threads.submit(() -> gate.inTurn("victim", () -> order.add("victim"))));
        Thread.sleep(300);
        assertEquals(List.of(), order);
        slowFileMayFinish.countDown();
        for (Future<?> one : all) {
            one.get();
        }
        assertEquals("victim", order.get(0), order.toString());
    }

    @Test
    void aFileThatWaitsTooLongIsRefusedAndWasNeverLoaded() throws Exception {
        UploadGate gate = new UploadGate(Duration.ofMillis(100));
        Future<?> slow = startSlowFile(gate, "a");
        AtomicInteger loaded = new AtomicInteger();
        assertThrows(UploadBusyException.class, () -> gate.inTurn("b", loaded::incrementAndGet));
        assertThrows(UploadBusyException.class, () -> gate.inTurn("a", loaded::incrementAndGet));
        assertEquals(0, loaded.get());
        slowFileMayFinish.countDown();
        slow.get();
        assertEquals(1, gate.inTurn("b", loaded::incrementAndGet));
    }

    @Test
    void refusesTooManyFilesOfOneUserAtOnceButNotOfOthers() throws Exception {
        UploadGate gate = new UploadGate();
        List<Future<?>> all = new ArrayList<>();
        all.add(startSlowFile(gate, "a"));
        for (int i = 1; i < UploadGate.MAX_FILES_PER_USER; i++) {
            all.add(threads.submit(() -> gate.inTurn("a", () -> 1)));
        }
        Thread.sleep(300);
        assertThrows(UploadBusyException.class, () -> gate.inTurn("a", () -> 1));
        Future<Integer> other = threads.submit(() -> gate.inTurn("b", () -> 2));
        slowFileMayFinish.countDown();
        assertEquals(2, other.get());
        for (Future<?> one : all) {
            one.get();
        }
    }

    @Test
    void theTurnIsGivenBackAfterAnyError() throws Exception {
        UploadGate gate = new UploadGate(Duration.ofMillis(100));
        assertThrows(IOException.class, () -> gate.inTurn("a", () -> {
            throw new IOException("upload broken");
        }));
        assertThrows(OutOfMemoryError.class, () -> gate.inTurn("a", () -> {
            throw new OutOfMemoryError("pretended");
        }));
        assertEquals(1, gate.inTurn("a", () -> 1));
        assertEquals(0, gate.users());
    }

    /** The server interrupts waiting requests when it shuts down. */
    @Test
    void anInterruptedWaitEndsAtOnce() throws Exception {
        UploadGate gate = new UploadGate();
        startSlowFile(gate, "a");
        CountDownLatch ended = new CountDownLatch(1);
        Thread waiting = new Thread(() -> {
            assertThrows(UploadBusyException.class, () -> gate.inTurn("b", () -> 1));
            ended.countDown();
        });
        waiting.start();
        Thread.sleep(200);
        waiting.interrupt();
        assertTrue(ended.await(2, TimeUnit.SECONDS));
    }

    private Future<?> startSlowFile(UploadGate gate, String user) throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Future<?> slow = threads.submit(() -> gate.inTurn(user, () -> {
            started.countDown();
            try {
                return slowFileMayFinish.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return false;
            }
        }));
        assertTrue(started.await(5, TimeUnit.SECONDS));
        return slow;
    }
}
