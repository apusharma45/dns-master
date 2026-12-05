package com.slowdns.connect;

import android.os.Handler;
import android.os.Looper;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Retains file operations and their UI results across Activity recreation. */
final class ProfileFileTasks {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Consumer<MainActivity>> pending = new ArrayDeque<>();
    private MainActivity owner;
    private boolean finished;

    void execute(Runnable task) { worker.execute(task); }
    void deliver(Consumer<MainActivity> result) {
        main.post(() -> {
            if (finished) return;
            if (owner == null) pending.add(result);
            else result.accept(owner);
        });
    }
    void attach(MainActivity activity) {
        owner = activity;
        while (!pending.isEmpty()) pending.remove().accept(owner);
    }
    void detach(MainActivity activity, boolean finishing) {
        if (owner == activity) owner = null;
        if (finishing) {
            finished = true;
            pending.clear();
            worker.shutdown();
        }
    }
}
