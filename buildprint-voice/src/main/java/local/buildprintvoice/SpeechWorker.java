package local.buildprintvoice;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.slf4j.LoggerFactory;

final class SpeechWorker {
    private static final java.util.concurrent.ExecutorService QUEUE = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("BuildPrint speech worker").factory());
    private static final java.util.concurrent.ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().daemon().name("BuildPrint speech timeout").factory());
    private static Process worker;
    private static DataInputStream responses;
    private static DataOutputStream requests;

    static void warm() {
        QUEUE.execute(() -> {
            try {
                ensureStarted();
            } catch (IOException | RuntimeException e) {
                LoggerFactory.getLogger(SpeechWorker.class).warn("Could not start speech helper", e);
            }
        });
    }

    static CompletableFuture<String> recognize(byte[] audio) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                ensureStarted();
                Process active = worker;
                var timeout = TIMER.schedule(() -> { active.destroyForcibly(); }, 120, TimeUnit.SECONDS);
                try {
                    return exchange(audio);
                } finally {
                    timeout.cancel(false);
                }
            } catch (IOException | RuntimeException e) {
                if (worker != null) worker.destroyForcibly();
                worker = null;
                throw new IllegalStateException("Speech helper failed", e);
            }
        }, QUEUE);
    }

    private static String exchange(byte[] audio) throws IOException {
        requests.writeInt(audio.length);
        requests.write(audio);
        requests.flush();
        int size = responses.readInt();
        if (size < 0 || size > 65536) throw new IOException("Invalid transcript frame");
        byte[] transcript = responses.readNBytes(size);
        if (transcript.length != size) throw new IOException("Truncated transcript");
        return new String(transcript, StandardCharsets.UTF_8);
    }

    private static void ensureStarted() throws IOException {
        if (worker != null && worker.isAlive()) return;
        var dir = VoiceClient.helperDirectory();
        worker = new ProcessBuilder(dir.resolve(".venv/Scripts/python.exe").toString(), "-X", "utf8",
                dir.resolve("transcribe.py").toString(), "--worker")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        requests = new DataOutputStream(new BufferedOutputStream(worker.getOutputStream()));
        responses = new DataInputStream(new BufferedInputStream(worker.getInputStream()));
    }
}
