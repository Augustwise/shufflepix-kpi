package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.common.api.Limits;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.event.ActionEvent;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.layout.GridPane;
import javafx.stage.Window;
import javafx.util.converter.IntegerStringConverter;

public class NewImageDialog extends Dialog<NewImageDialog.Result> {
    public record Result(int width, int height, Color background) {
    }

    private static final String WHITE = "Білий";
    private static final String TRANSPARENT = "Прозорий";
    private static final String CUSTOM = "Довільний";
    private static final String INVALID_FIELD_STYLE = "-fx-border-color: #b3261e; -fx-border-radius: 3;";

    public NewImageDialog(Window owner) {
        initOwner(owner);
        setTitle("Нове зображення");

        Spinner<Integer> width = dimensionSpinner(800);
        Spinner<Integer> height = dimensionSpinner(600);
        BooleanProperty submitted = new SimpleBooleanProperty();
        BooleanBinding widthInvalid = highlightInvalid(width, submitted);
        BooleanBinding heightInvalid = highlightInvalid(height, submitted);
        Label hint = new Label("Введіть ціле число від 1 до " + Limits.MAX_CANVAS_SIZE + " пікселів.");
        hint.setStyle("-fx-text-fill: #a1261f;");
        hint.visibleProperty().bind(widthInvalid.or(heightInvalid));
        ComboBox<String> background = new ComboBox<>();
        background.getItems().addAll(WHITE, TRANSPARENT, CUSTOM);
        background.setValue(WHITE);
        ColorPicker custom = new ColorPicker(javafx.scene.paint.Color.WHITE);
        custom.disableProperty().bind(background.valueProperty().isNotEqualTo(CUSTOM));

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.addRow(0, new Label("Ширина, пікселів:"), width);
        grid.addRow(1, new Label("Висота, пікселів:"), height);
        grid.addRow(2, new Label("Колір фону:"), background, custom);
        grid.add(hint, 0, 3, 3, 1);
        getDialogPane().setContent(grid);

        ButtonType create = new ButtonType("Створити", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Скасувати", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().addAll(create, cancel);
        getDialogPane().lookupButton(create).addEventFilter(ActionEvent.ACTION, event -> {
            submitted.set(true);
            if (widthInvalid.get() || heightInvalid.get()) {
                event.consume();
                (widthInvalid.get() ? width : height).requestFocus();
            }
        });

        setResultConverter(button -> {
            if (button != create) {
                return null;
            }
            Integer parsedWidth = parseDimension(width.getEditor().getText());
            Integer parsedHeight = parseDimension(height.getEditor().getText());
            if (parsedWidth == null || parsedHeight == null) {
                return null;
            }
            Color bg = switch (background.getValue()) {
                case TRANSPARENT -> Color.TRANSPARENT;
                case CUSTOM -> Color.fromFx(custom.getValue());
                default -> Color.WHITE;
            };
            return new Result(parsedWidth, parsedHeight, bg);
        });
    }

    private static Spinner<Integer> dimensionSpinner(int initialValue) {
        Spinner<Integer> spinner = new Spinner<>(1, Limits.MAX_CANVAS_SIZE, initialValue);
        spinner.setEditable(true);
        spinner.getValueFactory().setConverter(new IntegerStringConverter() {
            @Override
            public Integer fromString(String text) {
                Integer value = parseDimension(text);
                // A focus change commits the spinner before the Create button handles validation.
                return value == null ? spinner.getValue() : value;
            }
        });
        return spinner;
    }

    private static BooleanBinding highlightInvalid(Spinner<Integer> spinner, BooleanProperty submitted) {
        BooleanBinding invalid = Bindings.createBooleanBinding(
                () -> submitted.get() && parseDimension(spinner.getEditor().getText()) == null,
                submitted, spinner.getEditor().textProperty());
        spinner.styleProperty().bind(Bindings.when(invalid).then(INVALID_FIELD_STYLE).otherwise(""));
        return invalid;
    }

    private static Integer parseDimension(String text) {
        if (text == null) {
            return null;
        }
        try {
            int value = Integer.parseInt(text.strip());
            return value >= 1 && value <= Limits.MAX_CANVAS_SIZE ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
