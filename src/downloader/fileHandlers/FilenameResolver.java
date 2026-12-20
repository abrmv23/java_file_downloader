package downloader.fileHandlers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Нормализация имён файлов и разрешение конфликтов.
 */
public class FilenameResolver {

    private static final List<String> RESERVED = List.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private final Path dir;
    private final Set<String> usedNames = new HashSet<>();

    public FilenameResolver(Path dir) {
        this.dir = dir;
    }

    public synchronized Path uniquePath(String rawName) {
        String base = sanitize(rawName);
        if (base.isEmpty()) base = "file";
        String name = base;
        int i = 1;
        while (usedNames.contains(name.toLowerCase()) || Files.exists(dir.resolve(name)))
            name = insertSuffix(base, i++);
        usedNames.add(name.toLowerCase());
        return dir.resolve(name);
    }

    public static String sanitize(String name) {
        name = name.replace('\\', '_').replace('/', '_');
        name = name.replaceAll("[*?\"<>|:]", "_").trim();
        String upper = name.toUpperCase();
        for (String r : RESERVED) {
            if (upper.equals(r) || upper.startsWith(r + ".")) {
                name = "_" + name;
                break;
            }
        }
        StringBuilder sb = new StringBuilder(name);
        while (sb.length() > 1 &&
               (sb.charAt(sb.length() - 1) == '.' || sb.charAt(sb.length() - 1) == ' '))
            sb.setCharAt(sb.length() - 1, '_');
        return sb.toString();
    }

    static String insertSuffix(String name, int n) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0) return name + "(" + n + ")";
        return name.substring(0, dot) + "(" + n + ")" + name.substring(dot);
    }
}
