package dev.chetan.copilot.logs;

import dev.chetan.copilot.CopilotProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/** Follows the *.log files in a folder, one for each service, and remembers how far it has read. */
@Component
class LogFolderReader {

    private static final Logger log = LoggerFactory.getLogger(LogFolderReader.class);
    private static final int MAX_BYTES = 2_000_000; // per file and pass, so a huge file cannot fill the memory

    private final Path folder;
    private final LogService logs;
    private final JdbcClient jdbc;

    LogFolderReader(CopilotProperties properties, LogService logs, JdbcClient jdbc) {
        this.folder = properties.logsDir();
        this.logs = logs;
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${copilot.logs-interval:10s}")
    void read() {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".log")).toList()) {
                readNew(file);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read the log folder, will try again: {}", e.toString());
        }
    }

    @Scheduled(cron = "0 15 * * * *")
    void removeOld() {
        logs.removeOld();
    }

    void readNew(Path file) throws IOException {
        String name = file.getFileName().toString();
        long position = jdbc.sql("SELECT position FROM log_files WHERE name = ?").param(name)
                .query(Long.class).optional().orElse(0L);
        long size = Files.size(file);
        if (size < position) {
            position = 0; // replaced by a new file
        }
        if (size == position) {
            return;
        }
        byte[] bytes = new byte[(int) Math.min(size - position, MAX_BYTES)];
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            in.seek(position);
            in.readFully(bytes);
        }
        int end = lastLineEnd(bytes);
        if (end == 0 && bytes.length < MAX_BYTES) {
            return; // the last line is still being written
        }
        end = end == 0 ? bytes.length : end;
        List<LogLine> lines = LogParser.parse(name.replaceFirst("\\.log$", ""),
                new String(bytes, 0, end, StandardCharsets.UTF_8));
        int added = logs.store(lines);
        jdbc.sql("""
                        INSERT INTO log_files (name, position) VALUES (?, ?)
                        ON CONFLICT (name) DO UPDATE SET position = excluded.position""")
                .params(name, position + end).update();
        log.info("Read {} new lines from {}", added, name);
    }

    private static int lastLineEnd(byte[] bytes) {
        for (int i = bytes.length; i > 0; i--) {
            if (bytes[i - 1] == '\n') {
                return i;
            }
        }
        return 0;
    }
}
