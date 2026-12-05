package com.shufflepix.client.ui;

import com.shufflepix.client.config.ClientConfig;
import com.shufflepix.client.core.Editor;
import com.shufflepix.client.core.effect.Effect;
import com.shufflepix.client.core.image.RasterImage;
import com.shufflepix.client.core.model.Layer;
import com.shufflepix.client.core.model.Project;
import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.core.tool.PencilTool;
import com.shufflepix.client.core.tool.ShapeTool;
import com.shufflepix.client.core.tool.Tool;
import com.shufflepix.client.core.tool.ToolRegistry;
import com.shufflepix.client.io.ImageFileService;
import com.shufflepix.client.remote.ProjectStorage;
import com.shufflepix.client.remote.RestClient;
import com.shufflepix.client.remote.ServerApiClient;
import com.shufflepix.common.dto.ProjectDto;
import com.shufflepix.common.image.PixelEffects;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Point2D;
import javafx.geometry.Point3D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Reproduces table 2.14 of the course work (NFR-01, NFR-02).
 * Disabled in the regular test run; start it with {@code mvnw -P benchmark -pl shufflepix-client -am test}.
 */
@EnabledIfSystemProperty(named = "shufflepix.benchmark", matches = "true")
class PerformanceBenchmark {
    private static final Locale UK = Locale.forLanguageTag("uk-UA");
    private static final int REPEATS = Integer.getInteger("shufflepix.benchmark.repeats", 5);
    private static final int FULL_HD_WIDTH = 1920;
    private static final int FULL_HD_HEIGHT = 1080;
    private static final int PROJECT_SIDE = 1390;
    private static final int TRIAL_PROJECT_SIDE = 256;
    private static final int DRAG_STEPS = 10;
    private static final double START_X = 200;
    private static final double START_Y = 200;
    private static final double END_X = 400;
    private static final double END_Y = 300;

    private final List<Row> rows = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    @BeforeAll
    static void startJavaFx() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyStarted) {
            // Another test has started JavaFX.
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    void measuresNonFunctionalRequirements() throws Exception {
        System.out.println("Бенчмарк ShufflePix: повторів на операцію — " + REPEATS);
        measureEffects();
        measureTools();
        measureServer();

        String report = report();
        System.out.println();
        System.out.println(report);
        Path file = Path.of("target", "benchmark", "performance-report.md");
        Files.createDirectories(file.getParent());
        Files.writeString(file, report, StandardCharsets.UTF_8);
        System.out.println("Звіт збережено у " + file.toAbsolutePath());
    }

    // NFR-01: every effect is applied to a 1920 × 1080 raster; a new effect instance per run avoids its cache.
    private void measureEffects() {
        RasterImage source = gradient(FULL_HD_WIDTH, FULL_HD_HEIGHT);
        record Case(String label, String code, Map<String, Object> parameters) { }
        List<Case> cases = List.of(
                new Case("Чорно-білий ефект", PixelEffects.CODE_GRAYSCALE, Map.of()),
                new Case("Інфрачервоний ефект", PixelEffects.CODE_INFRARED, Map.of()),
                new Case("Негатив", PixelEffects.CODE_NEGATIVE, Map.of()),
                new Case("Сепія", PixelEffects.CODE_SEPIA, Map.of()),
                new Case("Розмиття з радіусом 5 пікселів", PixelEffects.CODE_BLUR,
                        Map.of(PixelEffects.PARAM_RADIUS, 5)),
                new Case("Розмиття з радіусом 50 пікселів", PixelEffects.CODE_BLUR,
                        Map.of(PixelEffects.PARAM_RADIUS, 50)));

        for (Case c : cases) {
            double[] samples = new double[REPEATS];
            for (int i = 0; i < REPEATS; i++) {
                Effect effect = Effect.create(c.code(), source, c.parameters());
                long start = System.nanoTime();
                Image result = effect.getImage();
                samples[i] = millisSince(start);
                check((int) result.getWidth() == FULL_HD_WIDTH && (int) result.getHeight() == FULL_HD_HEIGHT,
                        c.label() + ": неправильний розмір результату");
            }
            add("NFR-01", c.label() + " (1920 × 1080)", samples);
        }
    }

    // NFR-01: time from handing a mouse event to CanvasView until a snapshot of the canvas area
    // (canvas, grid and rulers) is ready. After release a control pixel of the layer must change.
    private void measureTools() throws Exception {
        onFx(() -> {
            Editor editor = new Editor();
            editor.setProject(Project.blank(FULL_HD_WIDTH, FULL_HD_HEIGHT, Color.WHITE));
            FXMLLoader loader = new FXMLLoader(MainController.class.getResource("main-view.fxml"));
            loader.setControllerFactory(type -> new MainController(editor, new ImageFileService(), null));
            Parent root = loader.load();
            Stage stage = new Stage();
            stage.setScene(new Scene(root, 1280, 800));
            MainController controller = loader.getController();
            controller.setStage(stage);
            stage.show();
            try {
                check(controller.getGridItem().isSelected(), "Сітку має бути увімкнено");
                check(controller.getRulersItem().isSelected(), "Шкали мають бути увімкнені");
                root.layout();
                Canvas canvas = controller.getCanvasView().getImageCanvas();
                Node canvasArea = controller.getCanvasArea();

                List<Tool> tools = ToolRegistry.createTools().stream()
                        // Test resources register extra tools; measure only the editor's own ones.
                        .filter(tool -> tool instanceof PencilTool || tool instanceof ShapeTool)
                        .toList();
                double[] firstStroke = stroke(editor, root, canvas, canvasArea, tools.getFirst());
                notes.add(String.format(UK, "Перший штрих після відкриття вікна (інструмент «%s», не входить у таблицю): "
                        + "перетягування %.2f мс, відпускання %.2f мс.", tools.getFirst().getName(),
                        firstStroke[0], firstStroke[1]));
                double[] dragMaxPerRun = new double[REPEATS];
                double[] releaseMaxPerRun = new double[REPEATS];
                List<String> names = new ArrayList<>();
                for (Tool tool : tools) {
                    names.add(tool.getName().toLowerCase(UK));
                    double[] drag = new double[REPEATS];
                    double[] release = new double[REPEATS];
                    for (int i = 0; i < REPEATS; i++) {
                        double[] times = stroke(editor, root, canvas, canvasArea, tool);
                        drag[i] = times[0];
                        release[i] = times[1];
                        dragMaxPerRun[i] = Math.max(dragMaxPerRun[i], drag[i]);
                        releaseMaxPerRun[i] = Math.max(releaseMaxPerRun[i], release[i]);
                    }
                    add("NFR-01", tool.getName() + ": перетягування (макс. із " + DRAG_STEPS + " подій)", drag);
                    add("NFR-01", tool.getName() + ": відпускання", release);
                }
                String all = String.join(", ", names);
                add("NFR-01", "Максимум серед інструментів (" + all + ") при перетягуванні", dragMaxPerRun);
                add("NFR-01", "Максимум серед інструментів (" + all + ") після відпускання", releaseMaxPerRun);
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    // One stroke from (200, 200) to (400, 300); returns the slowest drag and the release time, undone afterwards.
    private static double[] stroke(Editor editor, Parent root, Canvas canvas, Node canvasArea, Tool tool) {
        selectTool(root, tool);
        int[] control = controlPixel(tool);
        int before = layerPixel(editor, control);
        double drag = 0;
        mouse(canvas, MouseEvent.MOUSE_PRESSED, START_X, START_Y);
        for (int step = 1; step <= DRAG_STEPS; step++) {
            double x = START_X + (END_X - START_X) * step / DRAG_STEPS;
            double y = START_Y + (END_Y - START_Y) * step / DRAG_STEPS;
            long start = System.nanoTime();
            mouse(canvas, MouseEvent.MOUSE_DRAGGED, x, y);
            canvasArea.snapshot(null, null);
            drag = Math.max(drag, millisSince(start));
        }
        long start = System.nanoTime();
        mouse(canvas, MouseEvent.MOUSE_RELEASED, END_X, END_Y);
        canvasArea.snapshot(null, null);
        double release = millisSince(start);

        check(layerPixel(editor, control) != before,
                tool.getName() + ": контрольний піксель не змінився після відпускання");
        editor.undo();
        check(layerPixel(editor, control) == before,
                tool.getName() + ": скасування не відновило контрольний піксель");
        return new double[] {drag, release};
    }

    // NFR-02: client and server run in separate processes and talk over HTTP.
    private void measureServer() {
        ClientConfig config = ClientConfig.load();
        RestClient rest = new RestClient(config.getServerUrl(), config.getConnectTimeout(),
                config.getRequestTimeout());
        ImageFileService images = new ImageFileService();
        ProjectStorage storage = new ProjectStorage(new ServerApiClient(rest), images);
        try {
            storage.catalog();
        } catch (RuntimeException e) {
            String message = "NFR-02 пропущено: сервер " + config.getServerUrl() + " недоступний ("
                    + e.getMessage() + "). Запустіть сервер і повторіть бенчмарк.";
            notes.add(message);
            System.out.println(message);
            return;
        }

        List<UUID> created = new ArrayList<>();
        try {
            // Trial run with a smaller project, as described in the course work.
            Project trial = testProject(TRIAL_PROJECT_SIDE);
            ProjectDto trialSaved = storage.saveAsNew(trial, "Бенчмарк NFR-02 (пробний)");
            created.add(trialSaved.id());
            storage.thumbnail(trialSaved.id());
            renderAll(storage.open(trialSaved.id()));

            Project project = testProject(PROJECT_SIDE);
            long pngBytes = project.getLayers().stream()
                    .mapToLong(layer -> images.encodePng(layer.getContent().getImage()).length)
                    .sum();
            String size = String.format(UK, "%.2f МБ", pngBytes / 1_000_000.0);
            notes.add(String.format(UK, "Тестовий проєкт NFR-02: 3 шари %d × %d, сумарний обсяг PNG %,d байт (%s). "
                    + "Сервер: %s.", PROJECT_SIDE, PROJECT_SIDE, pngBytes, size, config.getServerUrl()));

            double[] save = new double[REPEATS];
            double[] open = new double[REPEATS];
            double[] thumbnail = new double[REPEATS];
            for (int i = 0; i < REPEATS; i++) {
                long start = System.nanoTime();
                ProjectDto saved = storage.saveAsNew(project, "Бенчмарк NFR-02 #" + (i + 1));
                save[i] = millisSince(start);
                created.add(saved.id());

                start = System.nanoTime();
                Project opened = storage.open(saved.id());
                renderAll(opened);
                open[i] = millisSince(start);
                check(opened.getLayers().size() == 3, "Відкритий проєкт має містити 3 шари");
                check(opened.getLayers().get(2).getEffects().size() == 1, "Ефект верхнього шару не відновлено");

                start = System.nanoTime();
                byte[] thumb = storage.thumbnail(saved.id());
                thumbnail[i] = millisSince(start);
                check(thumb != null && thumb.length > 0, "Сервер повернув порожню мініатюру");
            }
            add("NFR-02", "Збереження проєкту обсягом " + size + " через HTTP", save);
            add("NFR-02", "Відкриття проєкту з читанням усіх трьох PNG", open);
            add("NFR-02", "Отримання готової мініатюри окремим запитом", thumbnail);
        } finally {
            for (UUID id : created) {
                try {
                    storage.delete(id);
                } catch (RuntimeException e) {
                    notes.add("Не вдалося видалити тестовий проєкт " + id + ": " + e.getMessage());
                }
            }
        }
    }

    // Three opaque noise layers that barely compress (~19.9 MB of PNG at 1390 × 1390); the top one has sepia.
    private static Project testProject(int side) {
        Random random = new Random(20261205L);
        Project project = new Project(side, side, Color.WHITE);
        project.setName("Бенчмарк NFR-02");
        project.addLayer(0, new Layer("Фон", noise(side, random)));
        project.addLayer(1, new Layer("Шум", noise(side, random)));
        Layer top = new Layer("Шум із сепією", noise(side, random));
        top.applyEffect(PixelEffects.CODE_SEPIA, Map.of());
        project.addLayer(2, top);
        return project;
    }

    private static void renderAll(Project project) {
        for (Layer layer : project.getLayers()) {
            layer.getRendered().getImage();
        }
    }

    private static RasterImage noise(int side, Random random) {
        int[] pixels = new int[side * side];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF000000 | random.nextInt(0x1000000);
        }
        return raster(side, side, pixels);
    }

    private static RasterImage gradient(int width, int height) {
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = (x * 255) / width;
                int g = (y * 255) / height;
                int b = (x + y) & 0xFF;
                pixels[y * width + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        return raster(width, height, pixels);
    }

    private static RasterImage raster(int width, int height, int[] pixels) {
        WritableImage image = new WritableImage(width, height);
        image.getPixelWriter().setPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        return new RasterImage(image);
    }

    private static void selectTool(Parent root, Tool tool) {
        root.lookupAll(".toggle-button").stream()
                .map(ToggleButton.class::cast)
                .filter(button -> tool.getId().equals(button.getUserData()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Немає кнопки інструмента " + tool.getName()))
                .fire();
    }

    // A pixel the stroke from (200, 200) to (400, 300) must cover.
    private static int[] controlPixel(Tool tool) {
        if (tool instanceof ShapeTool.Rectangle || tool instanceof ShapeTool.Ellipse) {
            return new int[] {300, 200};
        }
        return new int[] {300, 250};
    }

    private static int layerPixel(Editor editor, int[] point) {
        return editor.getProject().getActiveLayer().getContent().getImage().getPixelReader()
                .getArgb(point[0], point[1]);
    }

    private static void mouse(Node node, EventType<MouseEvent> type, double x, double y) {
        Point2D point = node.localToScene(x, y);
        node.fireEvent(new MouseEvent(type, point.getX(), point.getY(), 0, 0,
                MouseButton.PRIMARY, 1, false, false, false, false, type != MouseEvent.MOUSE_RELEASED,
                false, false, false, false, type == MouseEvent.MOUSE_PRESSED,
                new PickResult(node, new Point3D(x, y, 0), 1)));
    }

    private void add(String code, String operation, double[] samples) {
        Row row = new Row(code, operation, samples.clone());
        rows.add(row);
        System.out.printf(UK, "  %s  %-70s макс. %8.2f мс%n", code, operation, row.max());
    }

    private String report() {
        StringBuilder out = new StringBuilder();
        out.append("# Результати вимірювання продуктивності ShufflePix\n\n");
        out.append("- Дата: ").append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")))
                .append('\n');
        out.append("- ОС: ").append(System.getProperty("os.name")).append(' ')
                .append(System.getProperty("os.version")).append('\n');
        String cpu = System.getenv("PROCESSOR_IDENTIFIER");
        out.append("- Процесор: ").append(cpu == null ? "невідомо" : cpu)
                .append(", логічних ядер: ").append(Runtime.getRuntime().availableProcessors()).append('\n');
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            out.append(String.format(UK, "- ОЗП: %.1f ГБ%n", os.getTotalMemorySize() / (1024.0 * 1024 * 1024)));
        }
        out.append("- Java: ").append(System.getProperty("java.version")).append(" (")
                .append(System.getProperty("java.vendor")).append(")\n");
        out.append("- Повторів на операцію: ").append(REPEATS)
                .append(". «Макс.» — найбільший час серед повторів, як у таблиці 2.14.\n");
        for (String note : notes) {
            out.append("- ").append(note).append('\n');
        }
        out.append("\n| Код | Операція | Макс., мс | Мін., мс | Медіана, мс | Усі заміри, мс |\n");
        out.append("|---|---|---:|---:|---:|---|\n");
        for (Row row : rows) {
            out.append("| ").append(row.code())
                    .append(" | ").append(row.operation())
                    .append(" | ").append(ms(row.max()))
                    .append(" | ").append(ms(row.min()))
                    .append(" | ").append(ms(row.median()))
                    .append(" | ").append(Arrays.stream(row.samples()).mapToObj(PerformanceBenchmark::ms)
                            .collect(Collectors.joining("; ")))
                    .append(" |\n");
        }
        return out.toString();
    }

    private static String ms(double value) {
        return String.format(UK, "%.2f", value);
    }

    private static double millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000.0;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(5, TimeUnit.MINUTES);
    }

    record Row(String code, String operation, double[] samples) {
        double max() {
            return Arrays.stream(samples).max().orElse(0);
        }

        double min() {
            return Arrays.stream(samples).min().orElse(0);
        }

        double median() {
            double[] sorted = samples.clone();
            Arrays.sort(sorted);
            int middle = sorted.length / 2;
            return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
        }
    }
}
