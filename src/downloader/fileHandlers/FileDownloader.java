package downloader.fileHandlers;

import downloader.Task;
import downloader.UrlUtils;
import downloader.progress.FileProgressTracker;
import downloader.progress.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;

/**
 * Загрузка одного файла с повторными попытками.
 * Временные ошибки (сеть, 5xx, 429) повторяются с экспоненциальной задержкой,
 * Постоянные (4xx) — сразу переводят задачу в FAILED.
 */
public class FileDownloader {

    static final int BUFFER = 64 * 1024;
    static final Duration TIMEOUT = Duration.ofSeconds(30);
    static final long MAX_BACKOFF_MS = 30_000;

    private final Path outDir;
    private final FilenameResolver resolver;
    private final int maxRetries;
    private final FileProgressTracker tracker;
    private final Object nameLock;        

    public FileDownloader(Path outDir, FilenameResolver resolver, int maxRetries,
                          FileProgressTracker tracker, Object nameLock) {
        this.outDir = outDir;
        this.resolver = resolver;
        this.maxRetries = maxRetries;
        this.tracker = tracker;
        this.nameLock = nameLock;
        this.http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(TIMEOUT)
                .build();
    }

    private final HttpClient http;

    static final class FatalException extends RuntimeException { FatalException(String m) { super(m); } }
    static final class TransientException extends RuntimeException { TransientException(String m) { super(m); } }
    static final class CancelledException extends RuntimeException {}

    public void download(Task t) {
        t.startedAt = System.currentTimeMillis();
        t.state = Task.State.RUNNING;
        Logger.info("Начало загрузки: " + t.uri);

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            if (t.cancelled) break;
            t.attempts = attempt;
            tracker.setState(t.num, attempt > 1 ? FileProgressTracker.State.RETRYING
                                                : FileProgressTracker.State.RUNNING, attempt);
            try {
                runOnce(t);
                t.state = Task.State.DONE;
                t.finishedAt = System.currentTimeMillis();
                tracker.finish(t.num, FileProgressTracker.State.DONE);
                Logger.info("Результат загрузки по URL (" + t.uri + "): OK");
                return;
            } catch (CancelledException c) {
                t.cancelled = true;
                t.state = Task.State.CANCELLED;
                t.finishedAt = System.currentTimeMillis();
                tracker.finish(t.num, FileProgressTracker.State.CANCELLED);
                return;
            } catch (FatalException e) {
                t.error = e.getMessage();
                break;                                   
            } catch (Exception e) {  
                t.error = shortName(e) + ": " + e.getMessage();
                if (attempt < maxRetries && !t.cancelled) {
                    Logger.info("Попытка " + attempt + " по URL (" + t.uri + ") не удалась: "
                            + t.error + " — повтор через " + backoffMs(attempt) / 1000 + " с");
                    sleepBackoff(t, attempt);
                    t.downloaded = 0;  
                } else break;
            }
        }

        if (t.cancelled) {
            t.state = Task.State.CANCELLED;
            tracker.finish(t.num, FileProgressTracker.State.CANCELLED);
        } else {
            t.state = Task.State.FAILED;
            t.finishedAt = System.currentTimeMillis();
            tracker.fail(t.num, t.error);
            Logger.error("Загрузка по URL (" + t.uri + ") не удалась: " + t.error);
        }
    }

    private void runOnce(Task t) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(t.uri)
                .timeout(TIMEOUT)
                .header("User-Agent", "MultiThreadedFileDownloader/1.0")
                .GET()
                .build();

        HttpResponse<InputStream> resp = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        int code = resp.statusCode();
        Logger.info("Результат загрузки по URL (" + t.uri + "): " + code);
        if (code != 200) {
            resp.body().close();
            if (code >= 500 || code == 429) throw new TransientException("HTTP " + code);
            throw new FatalException("HTTP " + code + " — постоянная ошибка, повторы не выполняются");
        }

        long total = resp.headers().firstValueAsLong("Content-Length").orElse(-1);
        String disposition = resp.headers().firstValue("Content-Disposition").orElse("");

        String name = UrlUtils.fileNameFromDisposition(disposition);  
        if (name.isEmpty()) name = UrlUtils.fileNameFrom(t.uri);       
        if (name.isEmpty()) name = "file_" + t.num;                  

        Path target;
        synchronized (nameLock) {          
            target = resolver.uniquePath(name);
        }
        t.fileName = target.getFileName().toString();
        tracker.setName(t.num, t.fileName);
        t.total = total;
        tracker.setTotal(t.num, total);

        Path part = outDir.resolve(target.getFileName() + ".part");
        long downloaded = 0;
        try {
            try (InputStream in = resp.body();
                 var out = Files.newOutputStream(part, StandardOpenOption.CREATE,
                         StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] buf = new byte[BUFFER];
                while (true) {
                    if (t.cancelled) throw new CancelledException();   
                    int n = in.read(buf);
                    if (n < 0) break;
                    out.write(buf, 0, n);
                    downloaded += n;
                    t.downloaded = downloaded;
                    tracker.update(t.num, downloaded);
                }
            }
        } catch (Exception e) {
            deleteQuietly(part); 
            throw e;
        }

        synchronized (nameLock) {
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void sleepBackoff(Task t, int attempt) {
        try {
            Thread.sleep(backoffMs(attempt));
        } catch (InterruptedException ie) {
            t.cancelled = true;
            Thread.currentThread().interrupt();
        }
    }

    static long backoffMs(int attempt) {
        return Math.min(1000L << (attempt - 1), MAX_BACKOFF_MS);  
    }

    private static void deleteQuietly(Path p) {
        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
    }

    private static String shortName(Exception e) {
        String n = e.getClass().getSimpleName();
        return n.endsWith("Exception") ? n.substring(0, n.length() - 9) : n;
    }
}
