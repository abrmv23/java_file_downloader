package downloader.progress;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class Logger {

    private static final DateTimeFormatter FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private Logger() {}

    public static void info(String msg) {
        FileProgressTracker.logOver("[" + LocalDateTime.now().format(FMT) + "] " + msg);
    }

    public static void error(String msg) {
        FileProgressTracker.logOver("[" + LocalDateTime.now().format(FMT) + "] ОШИБКА: " + msg);
    }
}
