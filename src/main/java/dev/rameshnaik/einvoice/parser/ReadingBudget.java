package dev.rameshnaik.einvoice.parser;

import com.sun.management.ThreadMXBean;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.time.Duration;

/**
 * What reading one uploaded file may cost: the PDF, its attachment list and the XML together. A file of less than 1 KB
 * can make a PDF library fill the whole heap, so the size of the upload says nothing. Instead this measures what the
 * reading thread really allocates, and how long it takes.
 * <p>
 * This is a check, not a wall: Java cannot stop a thread in the middle of a calculation or of one big allocation. It
 * works because the code that reads the file asks here again and again. Only the last step, from the finished XML tree to
 * the invoice, is checked once at the end. New code that reads files must ask too, and must never allocate a size it
 * found in the file.
 * <p>
 * Java counts all memory the thread ever allocated, also what is free again. So the memory in use at one moment is
 * never more than this count. An instance belongs to the thread that created it.
 */
final class ReadingBudget {

    /** The Docker image has a heap of 384 MB on a 512 MB plan, and only one file is read at a time. */
    static final long MAX_ALLOCATED_BYTES = 96L * 1024 * 1024;
    static final Duration MAX_TIME = Duration.ofSeconds(10);

    /** Asking for every single byte would slow down normal files. Between two checks only little can happen. */
    private static final int STEPS_PER_CHECK = 256;
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();

    private final long maxAllocatedBytes;
    private final long maxNanos;
    private final long allocatedAtStart;
    private final long startNanos = System.nanoTime();
    private int steps;

    ReadingBudget() {
        this(MAX_ALLOCATED_BYTES, MAX_TIME);
    }

    ReadingBudget(long maxAllocatedBytes, Duration maxTime) {
        this.maxAllocatedBytes = maxAllocatedBytes;
        this.maxNanos = maxTime.toNanos();
        this.allocatedAtStart = THREADS.getCurrentThreadAllocatedBytes();
        if (allocatedAtStart < 0) {
            // Without the count there is no protection, so refuse to read files instead of reading them unprotected.
            throw new IllegalStateException("This Java runtime does not count allocated memory per thread.");
        }
    }

    /** For steps that handle one byte. */
    void step() {
        if (++steps >= STEPS_PER_CHECK) {
            check();
        }
    }

    /** For steps that can do more than that. */
    void check() {
        steps = 0;
        if (THREADS.getCurrentThreadAllocatedBytes() - allocatedAtStart > maxAllocatedBytes) {
            throw tooComplex();
        }
        if (System.nanoTime() - startNanos > maxNanos) {
            throw new InvalidInvoiceFileException("Reading this file takes too long, so it was refused.");
        }
    }

    /** Checks at every read, so whoever reads this stream works within the budget. */
    InputStream limit(InputStream source) {
        return new FilterInputStream(source) {
            @Override
            public int read() throws IOException {
                step();
                return in.read();
            }

            @Override
            public int read(byte[] b, int offset, int length) throws IOException {
                check();
                return in.read(b, offset, length);
            }
        };
    }

    static InvalidInvoiceFileException tooComplex() {
        return new InvalidInvoiceFileException("This file is too complex to be read safely.");
    }
}
