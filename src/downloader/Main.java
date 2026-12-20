package downloader;

import downloader.progress.FileProgressTracker;
import downloader.progress.Logger;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Точка входа.
 * Запуск: java -cp out downloader.Main [urls.txt] [каталог] [потоков] [повторов]
 * Команды во время работы: cancel <номер> | cancel all | status | exit
 */
public class Main {

    public static void main(String[] args) throws Exception {
        String urlsFile = args.length > 0 ? args[0] : "urls.txt";
        String outDir   = args.length > 1 ? args[1] : "downloads";
        int threads     = args.length > 2 ? Integer.parseInt(args[2]) : 4;
        int retries     = args.length > 3 ? Integer.parseInt(args[3]) : 3;

        Logger.info("Запуск программы");
        Logger.info("URL файл: " + urlsFile);

        Path out = Path.of(outDir);
        List<Task> tasks;
        try {
            tasks = new UrlParser().parse(urlsFile, out);
        } catch (Exception e) {
            Logger.error("Не удалось прочитать файл URL: " + e.getMessage());
            return;
        }
        if (tasks.isEmpty()) {
            Logger.info("Файл не содержит корректных URL. Завершение.");
            return;
        }

        int workers = Math.max(1, Math.min(threads, tasks.size()));
        Logger.info(String.format("Загружается %d файл(ов), потоков: %d, повторов: %d",
                tasks.size(), workers, retries));
        System.out.println("Команды: cancel <номер> | cancel all | status | exit");
        System.out.println();

        FileProgressTracker tracker = new FileProgressTracker();
        for (Task t : tasks) {
            tracker.register(t.num, t.uri == null ? "(ошибка разбора строки)" : UrlUtils.fileNameFrom(t.uri));
            if (t.uri == null) {                                 
                tracker.fail(t.num, t.error);
                Logger.error("[" + t.num + "] " + t.error);
            }
        }

        DownloadManager manager = new DownloadManager(tasks, out, workers, retries, tracker);

        ScheduledExecutorService ui = Executors.newSingleThreadScheduledExecutor();
        ui.scheduleAtFixedRate(tracker::renderAll, 300, 300, TimeUnit.MILLISECONDS);

        Thread cli = new Thread(() -> commandLoop(tasks, manager), "command-listener");
        cli.setDaemon(true);
        cli.start();

        manager.run();

        ui.shutdownNow();
        tracker.renderAll();      
        printReport(tasks);
        Logger.info("Завершение программы");
    }

    private static void commandLoop(List<Task> tasks, DownloadManager manager) {
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                if (line.equalsIgnoreCase("status")) {
                    for (Task t : tasks) {
                        String url = t.uri == null ? "(ошибка разбора строки)" : t.uri.toString();
                        String extra = t.error.isEmpty() ? "" : " [" + t.error + "]";
                        System.out.printf("  [%d] %-10s %s%s%n", t.num, t.state, url, extra);
                    }
                } else if (line.equalsIgnoreCase("cancel all")) {
                    manager.cancelAll();
                    System.out.println(">> Отмена всех загрузок.");
                } else if (line.equalsIgnoreCase("exit")) {
                    System.out.println(">> Завершение работы, отменяем активные загрузки.");
                    manager.cancelAll();
                    break;
                } else if (line.toLowerCase(Locale.ROOT).startsWith("cancel")) {
                    String arg = line.substring(6).trim();
                    Task t = findTask(tasks, arg);
                    if (t == null) {
                        System.out.println(">> Нет загрузки с номером " + arg);
                    } else if (t.isTerminal()) {
                        System.out.println(">> Загрузка " + t.num + " уже завершена со статусом " + t.state);
                    } else {
                        t.cancelled = true;                      // флаг: фактическую отмену делает рабочий поток
                        System.out.println(">> Отмена загрузки " + t.num + ".");
                    }
                } else {
                    System.out.println(">> Команды: cancel <номер> | cancel all | status | exit");
                }
            }
        } catch (Exception ignored) {

        }
    }

    private static Task findTask(List<Task> tasks, String arg) {
        try {
            int n = Integer.parseInt(arg);
            if (n >= 1 && n <= tasks.size()) return tasks.get(n - 1);
        } catch (NumberFormatException ignored) {}
        return null;
    }


    static void printReport(List<Task> tasks) {
        System.out.println();
        System.out.println("==== ИТОГОВЫЙ ОТЧЁТ ====");
        System.out.printf("%-4s %-10s %-11s %-11s %-8s %-9s %-30s %s%n",
                "№", "Статус", "Размер", "Скачано", "Попыток", "Время", "Файл", "Причина");
        System.out.println("-".repeat(110));
        int ok = 0, failed = 0, cancelled = 0;
        long totalBytes = 0;
        for (Task t : tasks) {
            long time = t.startedAt == 0 ? 0
                    : (t.finishedAt == 0 ? System.currentTimeMillis() : t.finishedAt) - t.startedAt;
            System.out.printf("%-4d %-10s %-11s %-11s %-8d %-9s %-30s %s%n",
                    t.num, t.state,
                    FileProgressTracker.human(t.total),
                    FileProgressTracker.human(t.downloaded),
                    t.attempts,
                    String.format(Locale.ROOT, "%.1f с", time / 1000.0),
                    FileProgressTracker.shorten(t.fileName, 30),
                    t.error);
            if (t.state == Task.State.DONE) { ok++; totalBytes += t.downloaded; }
            else if (t.state == Task.State.CANCELLED) cancelled++;
            else failed++;
        }
        System.out.println("-".repeat(110));
        System.out.printf("Успешно: %d | Ошибок: %d | Отменено: %d | Всего скачано: %s%n",
                ok, failed, cancelled, FileProgressTracker.human(totalBytes));
    }
}
