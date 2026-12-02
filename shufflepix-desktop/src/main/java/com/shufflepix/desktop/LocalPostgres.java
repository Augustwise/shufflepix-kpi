package com.shufflepix.desktop;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

final class LocalPostgres implements AutoCloseable {
    private final Path bin;
    private final Path cluster;
    private final Path log;
    private final Path controlLog;
    private final String password;
    private final int port;

    private LocalPostgres(Path postgresHome, Path dataDirectory, String password, int port) {
        this.bin = postgresHome.resolve("bin");
        this.cluster = dataDirectory.resolve("database");
        this.log = dataDirectory.resolve("postgresql.log");
        this.controlLog = dataDirectory.resolve("postgresql-control.log");
        this.password = password;
        this.port = port;
    }

    static LocalPostgres start(Path postgresHome, Path dataDirectory) throws IOException {
        Path passwordFile = dataDirectory.resolve("database-password");
        boolean initialize = !Files.exists(dataDirectory.resolve("database"));
        if (initialize) {
            byte[] secret = new byte[32];
            new SecureRandom().nextBytes(secret);
            Files.writeString(passwordFile, HexFormat.of().formatHex(secret));
        }

        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        LocalPostgres database = new LocalPostgres(postgresHome, dataDirectory,
                Files.readString(passwordFile).strip(), port);
        if (initialize) {
            database.initialize(passwordFile);
        } else {
            // A previous desktop process may have been force-closed while its database was running.
            database.close();
        }
        try {
            database.run("pg_ctl", "-D", database.cluster.toString(), "-l", database.log.toString(),
                    "-w", "-t", "60", "-o", "-h 127.0.0.1 -p " + port, "start");
        } catch (IOException error) {
            try {
                database.close();
            } catch (IOException stopError) {
                error.addSuppressed(stopError);
            }
            throw error;
        }
        return database;
    }

    private void initialize(Path passwordFile) throws IOException {
        Path setup = Files.createTempDirectory(cluster.getParent(), "database-setup-");
        try {
            run("initdb", "-D", setup.toString(), "--username=shufflepix",
                    "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C",
                    "--locale-provider=icu", "--icu-locale=und", "--pwfile=" + passwordFile);
            Files.move(setup, cluster, ATOMIC_MOVE);
        } catch (IOException error) {
            try (var paths = Files.walk(setup)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            } catch (IOException cleanupError) {
                error.addSuppressed(cleanupError);
            }
            throw error;
        }
    }

    String jdbcUrl() {
        return "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
    }

    String password() {
        return password;
    }

    @Override
    public void close() throws IOException {
        switch (execute("pg_ctl", "-D", cluster.toString(), "status")) {
            case 0 -> run("pg_ctl", "-D", cluster.toString(), "-w", "-t", "60", "-m", "fast", "stop");
            case 3 -> { }
            default -> throw new IOException("Не вдалося перевірити стан PostgreSQL. Журнал " + controlLog);
        }
    }

    private void run(String executable, String... arguments) throws IOException {
        int status = execute(executable, arguments);
        if (status != 0) {
            throw new IOException(executable + " завершився з кодом " + status + ". Журнали "
                    + controlLog + " та " + log);
        }
    }

    private int execute(String executable, String... arguments) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(bin.resolve(executable + ".exe").toString());
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(bin.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(controlLog.toFile()));
        // Use the Visual C++ libraries provided with the Java runtime when Windows has no system copy.
        Path runtimeBin = Path.of(System.getProperty("java.home"), "bin");
        builder.environment().merge("Path", runtimeBin.toString(), (existing, bundled) -> bundled + ";" + existing);
        Process process = builder.start();
        try {
            return process.waitFor();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Перервано виконання " + executable, error);
        }
    }
}
