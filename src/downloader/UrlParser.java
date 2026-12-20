package downloader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Чтение списка URL из текстового файла. */
public class UrlParser {

    public List<Task> parse(String urlsFile, Path outDir) throws IOException {
        Files.createDirectories(outDir);   
        List<Task> tasks = new ArrayList<>();
        int num = 0;
        for (String line : Files.readAllLines(Path.of(urlsFile), StandardCharsets.UTF_8)) {
            String url = line.trim();
            if (url.isEmpty() || url.startsWith("#")) continue;
            num++;
            try {
                tasks.add(new Task(num, UrlUtils.parse(url)));
            } catch (Exception e) {
                Task bad = new Task(num, null);
                bad.state = Task.State.BAD_URL;
                bad.error = "Не удалось разобрать URL: " + e.getMessage();
                tasks.add(bad);
            }
        }
        return tasks;
    }
}
