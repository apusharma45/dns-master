package com.slowdns.connect;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.Semaphore;

/** A bounded queue that never parks the shared SSH receiver behind one slow application. */
final class DownloadBuffer extends InputStream {
    private final int limit;
    private final Semaphore budget;
    private final Runnable overflow;
    private final ArrayDeque<byte[]> chunks = new ArrayDeque<>();
    private int offset;
    private int queued;
    private boolean eof;
    private boolean closed;
    private boolean failed;

    DownloadBuffer(int limit, Semaphore budget, Runnable overflow) {
        this.limit = limit;
        this.budget = budget;
        this.overflow = overflow;
    }

    OutputStream sink() {
        return new OutputStream() {
            @Override public void write(int value) throws IOException { write(new byte[] {(byte) value}); }
            @Override public void write(byte[] bytes, int start, int length) throws IOException {
                if (start < 0 || length < 0 || start > bytes.length - length) throw new IndexOutOfBoundsException();
                synchronized (DownloadBuffer.this) {
                    if (closed || eof || failed) throw new IOException("Download stream closed");
                    if (length == 0) return;
                    if (length > limit - queued || !budget.tryAcquire(length)) {
                        failed = true;
                        discard();
                        DownloadBuffer.this.notifyAll();
                    } else {
                        chunks.add(Arrays.copyOfRange(bytes, start, start + length));
                        queued += length;
                        DownloadBuffer.this.notifyAll();
                        return;
                    }
                }
                // Reset only this client. JSch catches the exception and closes only this SSH channel.
                overflow.run();
                throw new IOException("Download consumer stalled");
            }
            @Override public void close() {
                synchronized (DownloadBuffer.this) {
                    eof = true;
                    DownloadBuffer.this.notifyAll();
                }
            }
        };
    }

    @Override public synchronized int read(byte[] bytes, int start, int length) throws IOException {
        if (start < 0 || length < 0 || start > bytes.length - length) throw new IndexOutOfBoundsException();
        if (length == 0) return 0;
        while (chunks.isEmpty() && !eof && !closed && !failed) {
            try { wait(); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Download cancelled");
            }
        }
        if (closed || failed) throw new IOException("Download stream closed");
        if (chunks.isEmpty()) return -1;
        byte[] chunk = chunks.peek();
        int count = Math.min(length, chunk.length - offset);
        System.arraycopy(chunk, offset, bytes, start, count);
        offset += count;
        queued -= count;
        budget.release(count);
        if (offset == chunk.length) { chunks.remove(); offset = 0; }
        return count;
    }

    @Override public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) == -1 ? -1 : one[0] & 255;
    }

    @Override public synchronized void close() {
        closed = true;
        discard();
        notifyAll();
    }

    private void discard() {
        chunks.clear();
        offset = 0;
        budget.release(queued);
        queued = 0;
    }
}
