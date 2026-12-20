package downloader;

import downloader.fileHandlers.FileDownloader;
import downloader.fileHandlers.FilenameResolver;
import downloader.progress.FileProgressTracker;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Управление рабочими потоками: каждый поток берёт следующий URL через атомарный
 * счётчик. Лимит одновременных загрузок = число потоков; если URL меньше запрошенных потоков, создаётся только нужное число.
 */
public class DownloadManager {

    private final List<Task> tasks;
    private final Path outDir;
    private final int threads;
    private final int maxRetries;
    private final FileProgressTracker tracker;

    private final AtomicInteger urlIndex = new AtomicInteger(0);
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final FilenameResolver resolver;
    private final Object nameLock = new Object();

    public DownloadManager(List<Task> tasks, Path outDir, int threads, int maxRetries,
                           FileProgressTracker tracker) {
        this.tasks = tasks;
        this.outDir = outDir;
        this.threads = threads;
        this.maxRetries = maxRetries;
        this.tracker = tracker;
        this.resolver = new FilenameResolver(outDir);
    }

    public void run() throws InterruptedException {
        int workers = Math.max(1, Math.min(threads, tasks.size()));
        Thread[] pool = new Thread[workers];
        for (int i = 0; i < workers; i++) {
            pool[i] = new Thread(this::workerLoop, "downloader-" + (i + 1));
            pool[i].start();
        }
        for (Thread t : pool) t.join();
    }

    private void workerLoop() {
        FileDownloader downloader = new FileDownloader(outDir, resolver, maxRetries, tracker, nameLock);
        while (running.get()) {
            int idx = urlIndex.getAndIncrement();
            if (idx >= tasks.size()) break;
            Task t = tasks.get(idx);
            if (t.cancelled) continue;
            downloader.download(t);
        }
    }

    public void cancelAll() {
        running.set(false);
        for (Task t : tasks) t.cancelled = true;
    }
}
