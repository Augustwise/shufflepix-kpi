package com.shufflepix.client.ui;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.ui.dialog.ColorPickerDialog;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

import java.util.List;
import java.util.function.Consumer;

public class ColorPalette extends HBox {
    public record NamedColor(String hex, String name) {
    }

    public static final List<NamedColor> STANDARD_SWATCHES = List.of(
            new NamedColor("#000000", "Чорний"),
            new NamedColor("#7F7F7F", "Темно-сірий"),
            new NamedColor("#FFFFFF", "Білий"),
            new NamedColor("#C3C3C3", "Світло-сірий"),
            new NamedColor("#880015", "Темно-червоний"),
            new NamedColor("#ED1C24", "Червоний"),
            new NamedColor("#FF7F27", "Помаранчевий"),
            new NamedColor("#FFF200", "Жовтий"),
            new NamedColor("#22B14C", "Зелений"),
            new NamedColor("#00A2E8", "Блакитний"),
            new NamedColor("#3F48CC", "Синій"),
            new NamedColor("#A349A4", "Фіолетовий"),
            new NamedColor("#B97A57", "Коричневий"),
            new NamedColor("#FFAEC9", "Рожевий"),
            new NamedColor("#B5E61D", "Салатовий"),
            new NamedColor("#99D9EA", "Світло-блакитний"));

    private final RadioButton strokeTarget = new RadioButton("Контур");
    private final RadioButton fillTarget = new RadioButton("Заливка");
    private final ColorButton strokePicker = new ColorButton(Color.BLACK, "Колір контуру");
    private final ColorButton fillPicker = new ColorButton(Color.WHITE, "Колір заливки");

    public ColorPalette(Consumer<Color> onStrokeChanged, Consumer<Color> onFillChanged) {
        setSpacing(6);
        setAlignment(Pos.CENTER_LEFT);
        ToggleGroup target = new ToggleGroup();
        strokeTarget.setToggleGroup(target);
        fillTarget.setToggleGroup(target);
        strokeTarget.setSelected(true);

        strokePicker.setOnColorPicked(onStrokeChanged);
        fillPicker.setOnColorPicked(onFillChanged);

        getChildren().addAll(strokeTarget, strokePicker, fillTarget, fillPicker, new Label("  "));
        for (NamedColor named : STANDARD_SWATCHES) {
            Region swatch = new Region();
            swatch.getStyleClass().add("palette-swatch");
            swatch.setStyle("-fx-background-color: " + named.hex() + ";");
            Tooltip.install(swatch, new Tooltip(named.name() + " (" + named.hex() + ")"));
            Color swatchColor = ColorPickerDialog.parseHex(named.hex());
            swatch.setOnMouseClicked(e -> {
                if (strokeTarget.isSelected()) {
                    strokePicker.setValue(swatchColor);
                    onStrokeChanged.accept(swatchColor);
                } else {
                    fillPicker.setValue(swatchColor);
                    onFillChanged.accept(swatchColor);
                }
            });
            getChildren().add(swatch);
        }
    }

    ColorButton getStrokePicker() {
        return strokePicker;
    }

    ColorButton getFillPicker() {
        return fillPicker;
    }

    RadioButton getStrokeTarget() {
        return strokeTarget;
    }

    RadioButton getFillTarget() {
        return fillTarget;
    }
}
