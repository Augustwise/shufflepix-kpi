package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.ui.CanvasView;
import com.shufflepix.client.ui.ColorPalette;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.util.Locale;
import java.util.function.IntConsumer;

public class ColorPickerDialog extends Dialog<Color> {
    static final double SPECTRUM_WIDTH = 220;
    static final double SPECTRUM_HEIGHT = 180;
    static final double HUE_BAR_WIDTH = 22;

    private static final String DEFAULT_TITLE = "Вибір кольору";
    private static final String INVALID_FIELD_STYLE = "-fx-border-color: #b3261e; -fx-border-radius: 3;";
    private static final LinearGradient HUE_GRADIENT = new LinearGradient(
            0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
            new Stop(0.0 / 6.0, javafx.scene.paint.Color.rgb(255, 0, 0)),
            new Stop(1.0 / 6.0, javafx.scene.paint.Color.rgb(255, 255, 0)),
            new Stop(2.0 / 6.0, javafx.scene.paint.Color.rgb(0, 255, 0)),
            new Stop(3.0 / 6.0, javafx.scene.paint.Color.rgb(0, 255, 255)),
            new Stop(4.0 / 6.0, javafx.scene.paint.Color.rgb(0, 0, 255)),
            new Stop(5.0 / 6.0, javafx.scene.paint.Color.rgb(255, 0, 255)),
            new Stop(6.0 / 6.0, javafx.scene.paint.Color.rgb(255, 0, 0))
    );

    private final Color initialColor;
    private final Canvas spectrumCanvas = new Canvas(SPECTRUM_WIDTH, SPECTRUM_HEIGHT);
    private final Canvas hueCanvas = new Canvas(HUE_BAR_WIDTH, SPECTRUM_HEIGHT);
    private final Rectangle newColorPreview = new Rectangle(76, 30);
    private final Slider redSlider = channelSlider(0, 255);
    private final Slider greenSlider = channelSlider(0, 255);
    private final Slider blueSlider = channelSlider(0, 255);
    private final Slider opacitySlider = channelSlider(0, 100);
    private final Spinner<Integer> redSpinner = new Spinner<>();
    private final Spinner<Integer> greenSpinner = new Spinner<>();
    private final Spinner<Integer> blueSpinner = new Spinner<>();
    private final Spinner<Integer> opacitySpinner = new Spinner<>();
    private final TextField hexField = new TextField();
    private final Label hexHint = new Label("Формат: #RRGGBB або #RRGGBBAA");

    private double hue;
    private double saturation;
    private double brightness;
    private int red;
    private int green;
    private int blue;
    private int alpha;
    private boolean updating;
    private boolean hexValid = true;

    public ColorPickerDialog(Window owner, Color initialColor) {
        this(owner, DEFAULT_TITLE, initialColor);
    }

    public ColorPickerDialog(Window owner, String title, Color initialColor) {
        this.initialColor = initialColor != null ? initialColor : Color.BLACK;
        initOwner(owner);
        setTitle(title != null && !title.isBlank() ? title : DEFAULT_TITLE);
        if (owner != null && owner.getScene() != null) {
            getDialogPane().getStylesheets().addAll(owner.getScene().getStylesheets());
        } else {
            var css = ColorPalette.class.getResource("styles.css");
            if (css != null) {
                getDialogPane().getStylesheets().add(css.toExternalForm());
            }
        }

        configureSpectrum();
        configureHueBar();
        configureChannels();
        configureHexField();

        VBox content = new VBox(12, new HBox(12, createPickerArea(), createControlsArea()), createSwatchesArea());
        getDialogPane().setContent(content);

        ButtonType apply = new ButtonType("Застосувати", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(apply, cancel);
        getDialogPane().lookupButton(apply).addEventFilter(ActionEvent.ACTION, event -> {
            if (!hexValid) {
                event.consume();
                hexField.requestFocus();
                return;
            }
            commitSpinners();
        });

        setResultConverter(button -> button == apply ? getSelectedColor() : null);

        setSelectedColor(this.initialColor);
    }

    public Color getSelectedColor() {
        return new Color(red, green, blue, alpha);
    }

    public void setSelectedColor(Color color) {
        Color safe = color != null ? color : Color.BLACK;
        red = safe.red();
        green = safe.green();
        blue = safe.blue();
        alpha = safe.alpha();
        updateHsbFromRgb();
        hexValid = true;
        syncControls(true);
    }

    public static Color parseHex(String text) {
        if (text == null) {
            return null;
        }
        String cleaned = text.strip();
        if (cleaned.startsWith("#")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.length() == 3 && cleaned.matches("^[0-9A-Fa-f]{3}$")) {
            int r = Integer.parseInt(cleaned.substring(0, 1), 16) * 17;
            int g = Integer.parseInt(cleaned.substring(1, 2), 16) * 17;
            int b = Integer.parseInt(cleaned.substring(2, 3), 16) * 17;
            return new Color(r, g, b, 255);
        }
        if (cleaned.length() == 6 && cleaned.matches("^[0-9A-Fa-f]{6}$")) {
            int r = Integer.parseInt(cleaned.substring(0, 2), 16);
            int g = Integer.parseInt(cleaned.substring(2, 4), 16);
            int b = Integer.parseInt(cleaned.substring(4, 6), 16);
            return new Color(r, g, b, 255);
        }
        if (cleaned.length() == 8 && cleaned.matches("^[0-9A-Fa-f]{8}$")) {
            int r = Integer.parseInt(cleaned.substring(0, 2), 16);
            int g = Integer.parseInt(cleaned.substring(2, 4), 16);
            int b = Integer.parseInt(cleaned.substring(4, 6), 16);
            int a = Integer.parseInt(cleaned.substring(6, 8), 16);
            return new Color(r, g, b, a);
        }
        return null;
    }

    public static String formatHex(Color color) {
        Color safe = color != null ? color : Color.BLACK;
        if (safe.alpha() == 255) {
            return String.format(Locale.ROOT, "#%02X%02X%02X", safe.red(), safe.green(), safe.blue());
        }
        return safe.toHex();
    }

    Canvas getSpectrumCanvas() {
        return spectrumCanvas;
    }

    Canvas getHueCanvas() {
        return hueCanvas;
    }

    Slider getRedSlider() {
        return redSlider;
    }

    Slider getGreenSlider() {
        return greenSlider;
    }

    Slider getBlueSlider() {
        return blueSlider;
    }

    Slider getOpacitySlider() {
        return opacitySlider;
    }

    Spinner<Integer> getRedSpinner() {
        return redSpinner;
    }

    Spinner<Integer> getGreenSpinner() {
        return greenSpinner;
    }

    Spinner<Integer> getBlueSpinner() {
        return blueSpinner;
    }

    Spinner<Integer> getOpacitySpinner() {
        return opacitySpinner;
    }

    TextField getHexField() {
        return hexField;
    }

    Label getHexHint() {
        return hexHint;
    }

    private HBox createPickerArea() {
        StackPane spectrumFrame = new StackPane(spectrumCanvas);
        spectrumFrame.setMaxSize(SPECTRUM_WIDTH, SPECTRUM_HEIGHT);
        spectrumFrame.getStyleClass().add("color-picker-canvas-frame");
        spectrumFrame.setCursor(Cursor.CROSSHAIR);

        StackPane hueFrame = new StackPane(hueCanvas);
        hueFrame.setMaxSize(HUE_BAR_WIDTH, SPECTRUM_HEIGHT);
        hueFrame.getStyleClass().add("color-picker-canvas-frame");
        hueFrame.setCursor(Cursor.HAND);

        HBox area = new HBox(8, spectrumFrame, hueFrame);
        area.setAlignment(Pos.TOP_LEFT);
        return area;
    }

    private VBox createControlsArea() {
        Rectangle currentRect = new Rectangle(76, 30, initialColor.toFx());
        StackPane currentSwatch = createPreviewSwatch(currentRect);
        currentSwatch.setCursor(Cursor.HAND);
        Tooltip.install(currentSwatch, new Tooltip("Повернути поточний колір"));
        currentSwatch.setOnMouseClicked(e -> setSelectedColor(initialColor));

        StackPane newSwatch = createPreviewSwatch(newColorPreview);

        VBox currentBox = new VBox(3, new Label("Поточний"), currentSwatch);
        VBox newBox = new VBox(3, new Label("Новий"), newSwatch);
        HBox previews = new HBox(12, currentBox, newBox);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        ColumnConstraints labelCol = new ColumnConstraints();
        ColumnConstraints sliderCol = new ColumnConstraints();
        sliderCol.setHgrow(Priority.ALWAYS);
        ColumnConstraints valueCol = new ColumnConstraints();
        grid.getColumnConstraints().addAll(labelCol, sliderCol, valueCol);

        grid.addRow(0, new Label("Червоний (R):"), redSlider, redSpinner);
        grid.addRow(1, new Label("Зелений (G):"), greenSlider, greenSpinner);
        grid.addRow(2, new Label("Синій (B):"), blueSlider, blueSpinner);

        HBox opacityBox = new HBox(4, opacitySpinner, new Label("%"));
        opacityBox.setAlignment(Pos.CENTER_LEFT);
        grid.addRow(3, new Label("Непрозорість:"), opacitySlider, opacityBox);

        grid.add(new Label("HEX:"), 0, 4);
        grid.add(hexField, 1, 4, 2, 1);

        hexHint.setStyle("-fx-text-fill: #a1261f; -fx-font-size: 11px;");
        hexHint.setVisible(false);
        hexHint.setManaged(false);
        grid.add(hexHint, 1, 5, 2, 1);

        return new VBox(10, previews, grid);
    }

    private VBox createSwatchesArea() {
        HBox row = new HBox(4);
        row.setAlignment(Pos.CENTER_LEFT);
        for (ColorPalette.NamedColor named : ColorPalette.STANDARD_SWATCHES) {
            Region swatch = new Region();
            swatch.getStyleClass().add("palette-swatch");
            swatch.setStyle("-fx-background-color: " + named.hex() + ";");
            Tooltip.install(swatch, new Tooltip(named.name() + " (" + named.hex() + ")"));
            Color swatchColor = parseHex(named.hex());
            swatch.setOnMouseClicked(e -> setSelectedColor(swatchColor));
            row.getChildren().add(swatch);
        }
        return new VBox(4, new Label("Стандартні кольори:"), row);
    }

    private static StackPane createPreviewSwatch(Rectangle fillRect) {
        StackPane pane = new StackPane(fillRect);
        pane.setMaxSize(fillRect.getWidth(), fillRect.getHeight());
        pane.setBackground(new Background(new BackgroundFill(CanvasView.CHECKERBOARD, null, null)));
        pane.setStyle("-fx-border-color: #777777; -fx-border-width: 1px;");
        return pane;
    }

    private void configureSpectrum() {
        spectrumCanvas.setOnMousePressed(this::handleSpectrumPointer);
        spectrumCanvas.setOnMouseDragged(this::handleSpectrumPointer);
    }

    private void handleSpectrumPointer(MouseEvent event) {
        saturation = Math.clamp(event.getX() / SPECTRUM_WIDTH, 0.0, 1.0);
        brightness = Math.clamp(1.0 - event.getY() / SPECTRUM_HEIGHT, 0.0, 1.0);
        updateFromHsb();
    }

    private void configureHueBar() {
        hueCanvas.setOnMousePressed(this::handleHuePointer);
        hueCanvas.setOnMouseDragged(this::handleHuePointer);
    }

    private void handleHuePointer(MouseEvent event) {
        hue = Math.clamp(event.getY() / SPECTRUM_HEIGHT, 0.0, 1.0) * 360.0;
        updateFromHsb();
    }

    private void configureChannels() {
        configureByteSpinner(redSpinner, 0, 255, value -> updateFromRgb(value, green, blue));
        configureByteSpinner(greenSpinner, 0, 255, value -> updateFromRgb(red, value, blue));
        configureByteSpinner(blueSpinner, 0, 255, value -> updateFromRgb(red, green, value));
        configureByteSpinner(opacitySpinner, 0, 100, this::updateFromOpacityPercent);

        redSlider.valueProperty().addListener((o, oldVal, newVal) -> {
            if (!updating && newVal != null) {
                updateFromRgb((int) Math.round(newVal.doubleValue()), green, blue);
            }
        });
        greenSlider.valueProperty().addListener((o, oldVal, newVal) -> {
            if (!updating && newVal != null) {
                updateFromRgb(red, (int) Math.round(newVal.doubleValue()), blue);
            }
        });
        blueSlider.valueProperty().addListener((o, oldVal, newVal) -> {
            if (!updating && newVal != null) {
                updateFromRgb(red, green, (int) Math.round(newVal.doubleValue()));
            }
        });
        opacitySlider.valueProperty().addListener((o, oldVal, newVal) -> {
            if (!updating && newVal != null) {
                updateFromOpacityPercent((int) Math.round(newVal.doubleValue()));
            }
        });
    }

    private void configureHexField() {
        hexField.getStyleClass().add("color-hex-field");
        hexField.setPromptText("#RRGGBB або #RRGGBBAA");
        hexField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (updating) {
                return;
            }
            Color parsed = parseHex(newVal);
            if (parsed == null) {
                hexValid = false;
                setHexErrorVisible(true);
                return;
            }
            hexValid = true;
            setHexErrorVisible(false);
            red = parsed.red();
            green = parsed.green();
            blue = parsed.blue();
            alpha = parsed.alpha();
            updateHsbFromRgb();
            syncControls(false);
        });
        hexField.setOnAction(e -> normalizeHexFieldIfValid());
        hexField.focusedProperty().addListener((obs, wasFocused, focused) -> {
            if (!focused) {
                normalizeHexFieldIfValid();
            }
        });
    }

    private void normalizeHexFieldIfValid() {
        if (!hexValid) {
            return;
        }
        updating = true;
        try {
            hexField.setText(formatHex(getSelectedColor()));
        } finally {
            updating = false;
        }
    }

    private void updateFromHsb() {
        javafx.scene.paint.Color fx = javafx.scene.paint.Color.hsb(hue, saturation, brightness);
        red = (int) Math.round(fx.getRed() * 255);
        green = (int) Math.round(fx.getGreen() * 255);
        blue = (int) Math.round(fx.getBlue() * 255);
        hexValid = true;
        syncControls(true);
    }

    private void updateFromRgb(int r, int g, int b) {
        red = Math.clamp(r, 0, 255);
        green = Math.clamp(g, 0, 255);
        blue = Math.clamp(b, 0, 255);
        updateHsbFromRgb();
        hexValid = true;
        syncControls(true);
    }

    private void updateFromOpacityPercent(int percent) {
        alpha = (int) Math.round(Math.clamp(percent, 0, 100) * 255.0 / 100.0);
        hexValid = true;
        syncControls(true);
    }

    private void updateHsbFromRgb() {
        javafx.scene.paint.Color fx = javafx.scene.paint.Color.rgb(red, green, blue);
        double nextSat = fx.getSaturation();
        double nextBright = fx.getBrightness();
        if (nextSat > 1e-6 && nextBright > 1e-6) {
            hue = fx.getHue();
        }
        saturation = nextSat;
        brightness = nextBright;
    }

    private void syncControls(boolean updateHexField) {
        updating = true;
        try {
            redSlider.setValue(red);
            greenSlider.setValue(green);
            blueSlider.setValue(blue);

            int opacityPercent = (int) Math.round(alpha * 100.0 / 255.0);
            opacitySlider.setValue(opacityPercent);

            setSpinnerValue(redSpinner, red);
            setSpinnerValue(greenSpinner, green);
            setSpinnerValue(blueSpinner, blue);
            setSpinnerValue(opacitySpinner, opacityPercent);

            newColorPreview.setFill(getSelectedColor().toFx());
            drawSpectrum();
            drawHueBar();

            if (updateHexField) {
                hexField.setText(formatHex(getSelectedColor()));
                setHexErrorVisible(false);
            }
        } finally {
            updating = false;
        }
    }

    private void setHexErrorVisible(boolean visible) {
        hexField.setStyle(visible ? INVALID_FIELD_STYLE : "");
        hexHint.setVisible(visible);
        hexHint.setManaged(visible);
    }

    private void drawSpectrum() {
        GraphicsContext gc = spectrumCanvas.getGraphicsContext2D();
        javafx.scene.paint.Color pureHue = javafx.scene.paint.Color.hsb(hue, 1.0, 1.0);
        gc.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, javafx.scene.paint.Color.WHITE),
                new Stop(1, pureHue)));
        gc.fillRect(0, 0, SPECTRUM_WIDTH, SPECTRUM_HEIGHT);

        gc.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, javafx.scene.paint.Color.TRANSPARENT),
                new Stop(1, javafx.scene.paint.Color.BLACK)));
        gc.fillRect(0, 0, SPECTRUM_WIDTH, SPECTRUM_HEIGHT);

        double x = saturation * SPECTRUM_WIDTH;
        double y = (1.0 - brightness) * SPECTRUM_HEIGHT;
        gc.setStroke(javafx.scene.paint.Color.WHITE);
        gc.setLineWidth(2.0);
        gc.strokeOval(x - 6, y - 6, 12, 12);
        gc.setStroke(javafx.scene.paint.Color.BLACK);
        gc.setLineWidth(1.2);
        gc.strokeOval(x - 5, y - 5, 10, 10);
    }

    private void drawHueBar() {
        GraphicsContext gc = hueCanvas.getGraphicsContext2D();
        gc.setFill(HUE_GRADIENT);
        gc.fillRect(0, 0, HUE_BAR_WIDTH, SPECTRUM_HEIGHT);

        double y = Math.clamp((hue / 360.0) * SPECTRUM_HEIGHT, 2, SPECTRUM_HEIGHT - 2);
        gc.setStroke(javafx.scene.paint.Color.BLACK);
        gc.setLineWidth(3.0);
        gc.strokeLine(0, y, HUE_BAR_WIDTH, y);
        gc.setStroke(javafx.scene.paint.Color.WHITE);
        gc.setLineWidth(1.5);
        gc.strokeLine(1, y, HUE_BAR_WIDTH - 1, y);
    }

    private void commitSpinners() {
        redSpinner.commitValue();
        greenSpinner.commitValue();
        blueSpinner.commitValue();
        opacitySpinner.commitValue();
    }

    private static Slider channelSlider(int min, int max) {
        Slider slider = new Slider(min, max, min);
        slider.setPrefWidth(135);
        return slider;
    }

    private void configureByteSpinner(Spinner<Integer> spinner, int min, int max, IntConsumer onChange) {
        SpinnerValueFactory.IntegerSpinnerValueFactory factory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, min);
        factory.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer value) {
                return Integer.toString(value == null ? min : Math.clamp(value, min, max));
            }

            @Override
            public Integer fromString(String text) {
                int fallback = factory.getValue() != null ? factory.getValue() : min;
                int resolved = parseClampedInt(text, min, max, fallback);
                String formatted = Integer.toString(resolved);
                if (!formatted.equals(text)) {
                    spinner.getEditor().setText(formatted);
                }
                return resolved;
            }
        });
        spinner.setValueFactory(factory);
        spinner.setEditable(true);
        spinner.setPrefWidth(68);
        spinner.valueProperty().addListener((o, oldVal, newVal) -> {
            if (!updating && newVal != null) {
                onChange.accept(newVal);
            }
        });
    }

    private static void setSpinnerValue(Spinner<Integer> spinner, int value) {
        spinner.getValueFactory().setValue(value);
        String formatted = Integer.toString(value);
        if (!formatted.equals(spinner.getEditor().getText())) {
            spinner.getEditor().setText(formatted);
        }
    }

    private static int parseClampedInt(String text, int min, int max, int fallback) {
        if (text == null) {
            return fallback;
        }
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return fallback;
        }
        try {
            long parsed = Long.parseLong(trimmed);
            if (parsed < min) {
                return min;
            }
            if (parsed > max) {
                return max;
            }
            return (int) parsed;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
