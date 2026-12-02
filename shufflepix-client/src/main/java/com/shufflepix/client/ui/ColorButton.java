package com.shufflepix.client.ui;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.ui.dialog.ColorPickerDialog;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.stage.Window;

import java.util.Objects;
import java.util.function.Consumer;

public class ColorButton extends Button {
    private static final double SWATCH_WIDTH = 22;
    private static final double SWATCH_HEIGHT = 14;

    private final ObjectProperty<Color> value = new SimpleObjectProperty<>(Color.BLACK);
    private final Rectangle colorFill = new Rectangle(SWATCH_WIDTH, SWATCH_HEIGHT);
    private final String dialogTitle;
    private Consumer<Color> onColorPicked = color -> { };

    public ColorButton(Color initialColor, String dialogTitle) {
        this.dialogTitle = dialogTitle != null && !dialogTitle.isBlank() ? dialogTitle : "Вибір кольору";

        StackPane swatch = new StackPane(colorFill);
        swatch.setMinSize(SWATCH_WIDTH, SWATCH_HEIGHT);
        swatch.setPrefSize(SWATCH_WIDTH, SWATCH_HEIGHT);
        swatch.setMaxSize(SWATCH_WIDTH, SWATCH_HEIGHT);
        swatch.setBackground(new Background(new BackgroundFill(CanvasView.CHECKERBOARD, null, null)));
        swatch.getStyleClass().add("color-button-swatch");

        getStyleClass().add("color-button");
        setGraphic(swatch);
        setGraphicTextGap(6);
        setAlignment(Pos.CENTER_LEFT);
        setTooltip(new Tooltip(this.dialogTitle + " — натисніть, щоб обрати колір"));

        value.addListener((obs, oldColor, newColor) -> refreshAppearance(newColor));
        setValue(initialColor != null ? initialColor : Color.BLACK);
        refreshAppearance(getValue());

        setOnAction(event -> openPicker());
    }

    public Color getValue() {
        return value.get();
    }

    public void setValue(Color color) {
        value.set(Objects.requireNonNull(color, "color"));
    }

    public ObjectProperty<Color> valueProperty() {
        return value;
    }

    public void setOnColorPicked(Consumer<Color> handler) {
        this.onColorPicked = handler != null ? handler : color -> { };
    }

    public String getDialogTitle() {
        return dialogTitle;
    }

    private void openPicker() {
        Window owner = getScene() != null ? getScene().getWindow() : null;
        new ColorPickerDialog(owner, dialogTitle, getValue()).showAndWait().ifPresent(chosen -> {
            setValue(chosen);
            onColorPicked.accept(chosen);
        });
    }

    private void refreshAppearance(Color color) {
        Color safe = color != null ? color : Color.BLACK;
        colorFill.setFill(safe.toFx());
        setText(ColorPickerDialog.formatHex(safe));
    }
}
