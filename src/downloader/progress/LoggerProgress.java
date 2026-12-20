package downloader.progress;

/* Логирующий индикатор на каждый поток. */
public final class LoggerProgress {

    private LoggerProgress() {}

    public static void started(int num, String url) {
    }

    public static void finished(int num, String url, int code) {
    }

    public static void failed(int num, String url, String reason) {
    }
}
