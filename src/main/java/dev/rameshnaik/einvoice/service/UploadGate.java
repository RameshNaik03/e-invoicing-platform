package dev.rameshnaik.einvoice.service;

import java.io.IOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Lets one uploaded file be read at a time, so the memory limits of several files cannot add up. PDF and XML files take
 * turns in the same queue.
 * <p>
 * The turns go by user: each user has at most one file in the common queue, and their other files wait behind it. So
 * someone who sends many slow files delays everyone else by one file, not by all of them.
 * <p>
 * Call this outside a database transaction and load the file inside the step. Then a waiting upload holds neither a
 * database connection nor a file in memory.
 */
@Component
public class UploadGate {

    /** Something that needs the turn, such as loading and reading the file. */
    @FunctionalInterface
    public interface Step<T> {
        T run() throws IOException;
    }

    static final int MAX_FILES_PER_USER = 20;
    /** Longer than two files may take at most, see the time limit in ReadingBudget. */
    private static final Duration MAX_WAIT = Duration.ofSeconds(25);

    private static final class UserQueue {
        private final Semaphore turn = new Semaphore(1, true);
        private int files;
    }

    private final Semaphore reader = new Semaphore(1, true);
    private final Map<String, UserQueue> queues = new HashMap<>();
    private final Duration maxWait;

    public UploadGate() {
        this(MAX_WAIT);
    }

    UploadGate(Duration maxWait) {
        this.maxWait = maxWait;
    }

    /** Runs the step when it is this user's turn. Throws UploadBusyException if that takes too long. */
    public <T> T inTurn(String user, Step<T> step) throws IOException {
        long deadline = System.nanoTime() + maxWait.toNanos();
        UserQueue own = join(user);
        try {
            waitFor(own.turn, deadline);
            try {
                waitFor(reader, deadline);
                try {
                    return step.run();
                } finally {
                    reader.release();
                }
            } finally {
                own.turn.release();
            }
        } finally {
            leave(user, own);
        }
    }

    private synchronized UserQueue join(String user) {
        UserQueue queue = queues.computeIfAbsent(user, name -> new UserQueue());
        if (queue.files >= MAX_FILES_PER_USER) {
            throw new UploadBusyException();
        }
        queue.files++;
        return queue;
    }

    private synchronized void leave(String user, UserQueue queue) {
        if (--queue.files == 0) {
            queues.remove(user);
        }
    }

    synchronized int users() {
        return queues.size();
    }

    private static void waitFor(Semaphore semaphore, long deadline) {
        try {
            if (!semaphore.tryAcquire(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                throw new UploadBusyException();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UploadBusyException();
        }
    }
}
