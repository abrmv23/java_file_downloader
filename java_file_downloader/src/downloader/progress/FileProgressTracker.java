package downloader.progress;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class FileProgressTracker {

    public enum State { WAITING, RUNNING, RETRYING, DONE, FAILED, CANCELLED, BAD_URL }

    static final class Info {
        volatile String  fileName   = "";
        volatile State   state      = State.WAITING;
        volatile long    downloaded = 0;
        volatile long    total      = -1;
        volatile int     attempt    = 1;
        volatile String  error      = "";
        volatile long    startTime  = System.currentTimeMillis();
        volatile long    finishTime = 0;
        long lastSampleTime = 0;
        long lastSampleBytes = 0;
        double speedBps = 0;
    }

    private static final Object RENDER_LOCK = new Object();
    public static Object renderLock() { return RENDER_LOCK; }

    private static FileProgressTracker current;

    private final Map<Integer, Info> rows = new TreeMap<>();
    private final Set<Integer> printedFinal = new HashSet<>();
    private int blockLines = 0; 
    private long lastSecond = -1;        
    private final boolean isTty = System.console() != null;

    public FileProgressTracker() {
        current = this;
    }

    public void register(int num, String fileName) {
        synchronized (RENDER_LOCK) {
            Info i = new Info();
            i.fileName = fileName == null ? "" : fileName;
            rows.put(num, i);
        }
    }

    public void setName(int num, String name) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i != null && name != null && !name.isEmpty()) i.fileName = name;
        }
    }

    public void setTotal(int num, long total) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i != null && total > 0) i.total = total;
        }
    }

    public void update(int num, long downloaded) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i != null) i.downloaded = downloaded;
        }
    }

    public void setState(int num, State state, int attempt) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i == null) return;
            i.state = state;
            if (attempt > 0) i.attempt = attempt;
        }
    }

    public void finish(int num, State state) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i == null) return;
            i.state = state;
            i.finishTime = System.currentTimeMillis();
        }
    }

    public void fail(int num, String error) {
        synchronized (RENDER_LOCK) {
            Info i = rows.get(num);
            if (i == null) return;
            i.state = State.FAILED;
            i.error = error == null ? "" : error;
            i.finishTime = System.currentTimeMillis();
        }
    }

    public void renderAll() {
        synchronized (RENDER_LOCK) {
            if (rows.isEmpty()) return;

            List<Integer> newFinals = new ArrayList<>();
            List<Integer> active = new ArrayList<>();
            for (Map.Entry<Integer, Info> e : rows.entrySet()) {
                int id = e.getKey();
                Info i = e.getValue();
                if (isFinal(i.state)) {
                    if (printedFinal.add(id)) newFinals.add(id);
                } else {
                    active.add(id);
                }
            }

            if (isTty) {
                eraseBlock();
                for (int id : newFinals) System.out.println(formatLine(id, rows.get(id)));
                drawBlock(active);
            } else {
                for (int id : newFinals) System.out.println(formatLine(id, rows.get(id)));
                long second = System.currentTimeMillis() / 3000;
                if (second != lastSecond) {
                    lastSecond = second;
                    for (int id : active) System.out.println(formatLine(id, rows.get(id)));
                }
            }
        }
    }

    public static void logOver(String msg) {
        synchronized (RENDER_LOCK) {
            if (current != null) current.eraseBlock();
            System.out.println(msg);
            if (current != null) current.redrawAfterLog();
        }
    }

    private void redrawAfterLog() {
        List<Integer> active = new ArrayList<>();
        for (Map.Entry<Integer, Info> e : rows.entrySet()) {
            if (!isFinal(e.getValue().state)) active.add(e.getKey());
        }
        drawBlock(active);
    }

    private void eraseBlock() {
        if (blockLines == 0) return;
        System.out.printf("\033[%dA\033[J", blockLines);
        blockLines = 0;
    }

    private void drawBlock(List<Integer> active) {
        StringBuilder sb = new StringBuilder();
        for (int id : active) sb.append(formatLine(id, rows.get(id))).append('\n');
        System.out.print(sb);
        blockLines = active.size();
    }

    private static boolean isFinal(State s) {
        return s == State.DONE || s == State.FAILED || s == State.CANCELLED || s == State.BAD_URL;
    }

    public static void sampleSpeed(Info i) {
        if (i.state != State.RUNNING && i.state != State.RETRYING) return;
        long now = System.currentTimeMillis();
        if (i.lastSampleTime == 0) {
            i.lastSampleTime = now;
            i.lastSampleBytes = i.downloaded;
            return;
        }
        long dt = now - i.lastSampleTime;
        if (dt < 400) return;
        double speed = (i.downloaded - i.lastSampleBytes) * 1000.0 / dt;
        i.speedBps = Math.max(0, speed);
        i.lastSampleBytes = i.downloaded;
        i.lastSampleTime = now;
    }

    private static String formatLine(int num, Info i) {
        String status = switch (i.state) {
            case WAITING   -> "ожидание ";
            case RUNNING   -> "загрузка  ";
            case RETRYING  -> "повтор    ";
            case DONE      -> "готово    ";
            case FAILED    -> "ошибка    ";
            case CANCELLED -> "отмена    ";
            case BAD_URL   -> "ошибка    ";
        };

        String bar;
        String size;
        if (i.total > 0) {
            bar = bar(20, 100.0 * i.downloaded / i.total);
            size = human(i.downloaded) + " / " + human(i.total);
        } else if (i.state == State.WAITING || i.state == State.BAD_URL) {
            bar = bar(20, 0);
            size = "0Б / ?";
        } else {
            bar = bar(20, -1);
            size = human(i.downloaded) + " / ?  ";
        }

        StringBuilder line = new StringBuilder();
        line.append(String.format("[%2d] %s %s %s", num, status, bar, size));
        if (i.state == State.RUNNING || i.state == State.RETRYING) {
            line.append(String.format(Locale.ROOT, "  %7s/с", human((long) i.speedBps)));
            if (i.total > 0 && i.speedBps > 0) {
                long eta = (long) ((i.total - i.downloaded) / i.speedBps);
                line.append(String.format("  осталось %02d:%02d", eta / 60, eta % 60));
            }
            line.append(String.format("  попытка %d", i.attempt));
        } else if (i.state == State.DONE || i.state == State.FAILED || i.state == State.CANCELLED) {
            long t = Math.max(0, i.finishTime - i.startTime);
            line.append(String.format(Locale.ROOT, "  %.1f с", t / 1000.0));
            if (!i.error.isEmpty()) line.append("  [").append(i.error).append("]");
        } else if (i.state == State.BAD_URL) {
            line.append("  0.0 с  [").append(i.error).append("]");
        }
        line.append("  ").append(shorten(i.fileName, 40));
        return line.toString();
    }

    static String bar(int width, double pct) {
        int filled = Math.max(0, Math.min(width, (int) Math.round(pct / 100.0 * width)));
        return "|" + "#".repeat(filled) + "-".repeat(width - filled) + "/";
    }

    public static String human(long v) {
        if (v < 0) return "?";
        if (v < 1024) return v + "Б";
        double kb = v / 1024.0, mb = kb / 1024.0, gb = mb / 1024.0;
        if (gb >= 1) return String.format(Locale.ROOT, "%.1fГБ", gb);
        if (mb >= 1) return String.format(Locale.ROOT, "%.1fМБ", mb);
        return String.format(Locale.ROOT, "%.0fКБ", kb);
    }

    public static String shorten(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? "..." + s.substring(s.length() - max + 2) : s;
    }
}
