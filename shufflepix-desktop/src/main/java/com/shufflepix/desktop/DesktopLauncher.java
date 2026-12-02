package com.shufflepix.desktop;

import com.shufflepix.client.Launcher;
import com.shufflepix.server.ShufflePixServerApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

import javax.swing.JOptionPane;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

public final class DesktopLauncher {
    private DesktopLauncher() {
    }

    public static void main(String[] args) {
        Path dataDirectory = Path.of(System.getenv("LOCALAPPDATA"), "ShufflePix");
        Path log = dataDirectory.resolve("shufflepix.log");
        try {
            Files.createDirectories(dataDirectory);
            try (FileChannel channel = FileChannel.open(dataDirectory.resolve("desktop.lock"), CREATE, WRITE);
                 FileLock lock = channel.tryLock()) {
                if (lock == null) {
                    showError("ShufflePix уже запущено для цього користувача.");
                    return;
                }
                Path applicationJar = Path.of(DesktopLauncher.class.getProtectionDomain()
                        .getCodeSource().getLocation().toURI());
                run(args, applicationJar.resolveSibling("postgresql"), dataDirectory, log);
            }
        } catch (Exception | LinkageError error) {
            try (PrintWriter writer = new PrintWriter(Files.newBufferedWriter(log, CREATE, APPEND))) {
                error.printStackTrace(writer);
            } catch (IOException loggingError) {
                error.addSuppressed(loggingError);
                error.printStackTrace();
            }
            showError("Не вдалося запустити або завершити роботу ShufflePix.\n"
                    + "Журнали роботи розташовані в " + dataDirectory);
            System.exit(1);
        }
    }

    private static void run(String[] args, Path postgresHome, Path dataDirectory, Path log) throws IOException {
        try (LocalPostgres database = LocalPostgres.start(postgresHome, dataDirectory);
             var server = new SpringApplicationBuilder(ShufflePixServerApplication.class)
                     .headless(false)
                     .run(
                             "--spring.config.location=classpath:/application.properties",
                             "--server.address=127.0.0.1",
                             "--server.port=0",
                             "--spring.datasource.url=" + database.jdbcUrl(),
                             "--spring.datasource.username=shufflepix",
                             "--spring.datasource.password=" + database.password(),
                             "--logging.file.name=" + log)) {
            int port = ((ServletWebServerApplicationContext) server).getWebServer().getPort();
            System.setProperty("shufflepix.server.url", "http://127.0.0.1:" + port);
            Launcher.main(args);
        }
    }

    private static void showError(String message) {
        JOptionPane.showMessageDialog(null, message, "ShufflePix", JOptionPane.ERROR_MESSAGE);
    }
}
