package com.shufflepix.client.ui;

import com.shufflepix.client.core.style.Color;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.DialogPane;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorPaletteTest {
    @BeforeAll
    static void initJavaFx() throws Exception {
        try {
            Platform.startup(() -> { });
        } catch (IllegalStateException alreadyInitialized) {
            // Another test has started JavaFX.
        }
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    void replacesStandardColorPickerAndUpdatesStrokeAndFillFromSwatches() throws Exception {
        onFx(() -> {
            List<Color> strokes = new ArrayList<>();
            List<Color> fills = new ArrayList<>();
            ColorPalette palette = new ColorPalette(strokes::add, fills::add);

            assertFalse(palette.getChildren().stream().anyMatch(ColorPicker.class::isInstance));
            assertEquals("#000000", palette.getStrokePicker().getText());
            assertEquals("#FFFFFF", palette.getFillPicker().getText());

            List<Region> swatches = palette.getChildren().stream()
                    .filter(node -> node.getStyleClass().contains("palette-swatch"))
                    .map(Region.class::cast)
                    .toList();
            assertEquals(ColorPalette.STANDARD_SWATCHES.size(), swatches.size());

            // Swatch #5 is red (#ED1C24) -> updates stroke because "Контур" is selected by default.
            click(swatches.get(5));
            Color red = new Color(0xED, 0x1C, 0x24, 255);
            assertEquals(red, palette.getStrokePicker().getValue());
            assertEquals("#ED1C24", palette.getStrokePicker().getText());
            assertEquals(List.of(red), strokes);
            assertTrue(fills.isEmpty());

            // Switch to "Заливка" and click swatch #9 (#00A2E8).
            palette.getFillTarget().setSelected(true);
            click(swatches.get(9));
            Color cyan = new Color(0x00, 0xA2, 0xE8, 255);
            assertEquals(cyan, palette.getFillPicker().getValue());
            assertEquals("#00A2E8", palette.getFillPicker().getText());
            assertEquals(List.of(cyan), fills);
            return null;
        });
    }

    @Test
    void colorButtonOpensUkrainianColorDialogAndAppliesChosenColor() throws Exception {
        onFx(() -> {
            List<Color> strokes = new ArrayList<>();
            List<Color> fills = new ArrayList<>();
            ColorPalette palette = new ColorPalette(strokes::add, fills::add);
            Stage stage = new Stage();
            stage.setScene(new Scene(palette, 900, 60));
            stage.show();
            try {
                // Cancel leaves color unchanged.
                interactWithChildDialog(stage, "Колір контуру", "#123456", "Скасувати");
                palette.getStrokePicker().fire();
                assertEquals(Color.BLACK, palette.getStrokePicker().getValue());
                assertTrue(strokes.isEmpty());

                // Apply updates button and notifies stroke listener.
                interactWithChildDialog(stage, "Колір контуру", "#12345680", "Застосувати");
                palette.getStrokePicker().fire();
                Color chosen = new Color(0x12, 0x34, 0x56, 0x80);
                assertEquals(chosen, palette.getStrokePicker().getValue());
                assertEquals("#12345680", palette.getStrokePicker().getText());
                assertEquals(List.of(chosen), strokes);
            } finally {
                stage.hide();
            }
            return null;
        });
    }

    private static void interactWithChildDialog(Stage owner, String expectedTitle, String hex, String buttonText) {
        Platform.runLater(() -> Window.getWindows().stream()
                .filter(window -> window instanceof Stage s && s.getOwner() == owner)
                .map(Stage.class::cast)
                .findFirst()
                .ifPresent(dialogStage -> {
                    assertEquals(expectedTitle, dialogStage.getTitle());
                    DialogPane pane = (DialogPane) dialogStage.getScene().getRoot();
                    TextField hexField = (TextField) pane.lookup(".color-hex-field");
                    hexField.setText(hex);
                    pane.getButtonTypes().stream()
                            .filter(type -> buttonText.equals(type.getText()))
                            .findFirst()
                            .ifPresent(type -> ((Button) pane.lookupButton(type)).fire());
                }));
    }

    private static void click(Node node) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5,
                MouseButton.PRIMARY, 1, false, false, false, false, false,
                false, false, false, false, true, null));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
