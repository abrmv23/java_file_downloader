package downloader;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Разбор URL и извлечение имени файла из ссылки или Content-Disposition. */
public final class UrlUtils {

    private UrlUtils() {}

    public static URI parse(String line) {
        String url = line.trim();
        URI uri = URI.create(url);
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")))
            throw new IllegalArgumentException("Поддерживаются только http/https: " + url);
        if (uri.getHost() == null || uri.getHost().isBlank())
            throw new IllegalArgumentException("Не удалось определить хост: " + url);
        return uri;
    }

    public static String fileNameFrom(URI uri) {
        String path = uri.getPath();
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        if (slash < 0) return "";
        String name = path.substring(slash + 1);
        if (name.isBlank()) return "";
        return URLDecoder.decode(name, StandardCharsets.UTF_8);
    }

    public static String fileNameFromDisposition(String header) {
        if (header == null || header.isBlank()) return "";
        for (String rawPart : header.split(";")) {
            String part = rawPart.trim();
            String lower = part.toLowerCase();
            if (lower.startsWith("filename*=")) {
                String v = decodeExtValue(part.substring(10).trim());
                if (!v.isEmpty()) return v;
            } else if (lower.startsWith("filename=")) {
                String v = part.substring(9).trim();
                if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\""))
                    v = v.substring(1, v.length() - 1);
                v = URLDecoder.decode(v, StandardCharsets.UTF_8);
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static String decodeExtValue(String v) {
        int q1 = v.indexOf('\'');
        int q2 = v.indexOf('\'', q1 + 1);
        if (q1 >= 0 && q2 > q1) v = v.substring(q2 + 1);
        return URLDecoder.decode(v, StandardCharsets.UTF_8);
    }
}
