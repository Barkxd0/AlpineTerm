package dev.aiwolfie.alpineterm;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/** The launcher owns its process timeout and cleanup even after the server becomes ready. */
final class ServiceLaunch {
    static String await(Callable<String> command, BooleanSupplier healthy) throws Exception {
        FutureTask<String> job = new FutureTask<>(command);
        Thread launcher = new Thread(job, "opencode-service-start");
        launcher.setDaemon(true);
        launcher.start();
        try {
            while (true) {
                try {
                    return job.get(300, TimeUnit.MILLISECONDS);
                } catch (TimeoutException pending) {
                    if (healthy.getAsBoolean() && !job.isDone()) return "";
                }
            }
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IllegalStateException("OpenCode launcher failed", cause);
        } catch (InterruptedException interrupted) {
            job.cancel(true);
            Thread.currentThread().interrupt();
            throw interrupted;
        }
    }
}
