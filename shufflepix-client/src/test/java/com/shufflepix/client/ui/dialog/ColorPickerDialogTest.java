package com.shufflepix.client.ui.dialog;

import com.shufflepix.client.core.style.Color;
import javafx.application.Platform;
import javafx.geometry.Point3D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorPickerDialogTest {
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
    void parseAndFormatHexSupports3And6And8DigitsAndRejectsInvalidValues() {
        assertEquals(Color.WHITE, ColorPickerDialog.parseHex("#FFF"));
        assertEquals(new Color(0, 255, 136, 255), ColorPickerDialog.parseHex("0f8"));
        assertEquals(new Color(0x12, 0xAB, 0x34, 255), ColorPickerDialog.parseHex("#12ab34"));
        assertEquals(new Color(0x12, 0xAB, 0x34, 0x80), ColorPickerDialog.parseHex(" #12AB3480 "));
        assertEquals(Color.TRANSPARENT, ColorPickerDialog.parseHex("#00000000"));

        for (String invalid : List.of("", "   ", "#", "#12", "#1234", "#12345", "#1234567", "#123456789", "#ZZZZZZ")) {
            assertNull(ColorPickerDialog.parseHex(invalid), "Should reject: " + invalid);
        }
        assertNull(ColorPickerDialog.parseHex(null));

        assertEquals("#12AB34", ColorPickerDialog.formatHex(new Color(0x12, 0xAB, 0x34, 255)));
        assertEquals("#12AB3480", ColorPickerDialog.formatHex(new Color(0x12, 0xAB, 0x34, 0x80)));
    }

    @Test
    void usesUkrainianLabelsAndButtonsWithoutEnglishDefaults() throws Exception {
        onFx(() -> {
            ColorPickerDialog dialog = new ColorPickerDialog(null, Color.BLACK);
            assertEquals("Вибір кольору", dialog.getTitle());
            assertEquals(List.of("Застосувати", "Скасувати"),
                    dialog.getDialogPane().getButtonTypes().stream().map(ButtonType::getText).toList());

            List<String> labels = collectLabels(dialog.getDialogPane().getContent());
            assertTrue(labels.contains("Поточний"));
            assertTrue(labels.contains("Новий"));
            assertTrue(labels.contains("Червоний (R):"));
            assertTrue(labels.contains("Зелений (G):"));
            assertTrue(labels.contains("Синій (B):"));
            assertTrue(labels.contains("Непрозорість:"));
            assertTrue(labels.contains("HEX:"));
            assertTrue(labels.contains("Стандартні кольори:"));

            for (String label : labels) {
                assertFalse(label.contains("Custom Color"));
                assertFalse(label.contains("Opacity"));
                assertFalse(label.contains("Web"));
                assertFalse(label.contains("Save"));
                assertFalse(label.contains("Cancel"));
            }
            return null;
        });
    }

    @Test
    void synchronizesSpectrumHueRgbOpacityAndHexControls() throws Exception {
        onFx(() -> {
            Color initial = new Color(10, 20, 30, 128);
            ColorPickerDialog dialog = new ColorPickerDialog(null, "Колір контуру", initial);
            assertEquals("Колір контуру", dialog.getTitle());
            assertEquals(initial, dialog.getSelectedColor());
            assertEquals("#0A141E80", dialog.getHexField().getText());
            assertEquals(50, dialog.getOpacitySpinner().getValue());

            dialog.getRedSlider().setValue(200);
            dialog.getGreenSlider().setValue(100);
            dialog.getBlueSlider().setValue(50);
            assertEquals(new Color(200, 100, 50, 128), dialog.getSelectedColor());
            assertEquals(200, dialog.getRedSpinner().getValue());
            assertEquals("#C8643280", dialog.getHexField().getText());

            dialog.getOpacitySpinner().getEditor().setText("100");
            dialog.getOpacitySpinner().commitValue();
            assertEquals(new Color(200, 100, 50, 255), dialog.getSelectedColor());
            assertEquals("#C86432", dialog.getHexField().getText());

            // Invalid/out-of-range spinner inputs recover safely.
            dialog.getRedSpinner().getEditor().setText("abc");
            dialog.getRedSpinner().commitValue();
            assertEquals(200, dialog.getRedSpinner().getValue());
            dialog.getRedSpinner().getEditor().setText("999");
            dialog.getRedSpinner().commitValue();
            assertEquals(255, dialog.getRedSpinner().getValue());

            // Clicking middle of hue bar (~180° cyan) and top-right of spectrum (S=1, B=1).
            press(dialog.getHueCanvas(), ColorPickerDialog.HUE_BAR_WIDTH / 2.0, ColorPickerDialog.SPECTRUM_HEIGHT / 2.0);
            press(dialog.getSpectrumCanvas(), ColorPickerDialog.SPECTRUM_WIDTH, 0);
            assertEquals(new Color(0, 255, 255, 255), dialog.getSelectedColor());
            assertEquals("#00FFFF", dialog.getHexField().getText());

            // Typing HEX updates RGB and alpha sliders/spinners.
            dialog.getHexField().setText("#FF880040");
            assertEquals(new Color(255, 136, 0, 64), dialog.getSelectedColor());
            assertEquals(255, dialog.getRedSpinner().getValue());
            assertEquals(136, dialog.getGreenSpinner().getValue());
            assertEquals(0, dialog.getBlueSpinner().getValue());
            assertEquals(25, dialog.getOpacitySpinner().getValue());
            return null;
        });
    }

    @Test
    void validatesHexOnApplyAndReturnsNullOnCancel() throws Exception {
        onFx(() -> {
            ColorPickerDialog dialog = new ColorPickerDialog(null, Color.BLACK);
            ButtonType applyType = dialog.getDialogPane().getButtonTypes().get(0);
            ButtonType cancelType = dialog.getDialogPane().getButtonTypes().get(1);
            Button apply = (Button) dialog.getDialogPane().lookupButton(applyType);
            Button cancel = (Button) dialog.getDialogPane().lookupButton(cancelType);

            dialog.show();
            try {
                dialog.getHexField().setText("#ZZZZ");
                assertTrue(dialog.getHexHint().isVisible());
                assertFalse(dialog.getHexField().getStyle().isEmpty());

                apply.fire();
                assertTrue(dialog.isShowing());

                dialog.getHexField().setText("#22B14C");
                assertFalse(dialog.getHexHint().isVisible());
                assertTrue(dialog.getHexField().getStyle().isEmpty());

                apply.fire();
                assertFalse(dialog.isShowing());
                assertEquals(new Color(0x22, 0xB1, 0x4C, 255), dialog.getResult());
            } finally {
                dialog.close();
            }

            ColorPickerDialog cancelled = new ColorPickerDialog(null, Color.WHITE);
            cancelled.show();
            try {
                cancelled.getHexField().setText("#ED1C24");
                ((Button) cancelled.getDialogPane().lookupButton(
                        cancelled.getDialogPane().getButtonTypes().get(1))).fire();
                assertFalse(cancelled.isShowing());
                assertNull(cancelled.getResult());
            } finally {
                cancelled.close();
            }
            return null;
        });
    }

    private static List<String> collectLabels(Node root) {
        List<String> result = new ArrayList<>();
        collectLabels(root, result);
        return result;
    }

    private static void collectLabels(Node node, List<String> out) {
        if (node instanceof Label label) {
            out.add(label.getText());
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                collectLabels(child, out);
            }
        }
    }

    private static void press(Node node, double x, double y) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_PRESSED, x, y, x, y,
                MouseButton.PRIMARY, 1, false, false, false, false, true,
                false, false, false, false, true,
                new PickResult(node, new Point3D(x, y, 0), 1)));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
