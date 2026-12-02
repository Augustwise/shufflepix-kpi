package com.shufflepix.client.ui;

import com.shufflepix.client.core.style.Color;
import com.shufflepix.client.ui.dialog.NewImageDialog;
import com.shufflepix.common.api.Limits;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DialogsTest {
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
    void standardAlertsUseUkrainianButtonLabels() throws Exception {
        onFx(() -> {
            Alert confirm = Dialogs.confirmAlert(null, "Продовжити?");
            assertEquals(List.of("Так", "Ні"),
                    confirm.getDialogPane().getButtonTypes().stream().map(ButtonType::getText).toList());

            Alert error = Dialogs.messageAlert(null, Alert.AlertType.ERROR, "Помилка", "Щось пішло не так");
            assertEquals(List.of("Гаразд"),
                    error.getDialogPane().getButtonTypes().stream().map(ButtonType::getText).toList());

            Alert warning = Dialogs.messageAlert(null, Alert.AlertType.WARNING, "Увага", "Попередження");
            assertEquals(List.of("Гаразд"),
                    warning.getDialogPane().getButtonTypes().stream().map(ButtonType::getText).toList());

            Alert info = Dialogs.messageAlert(null, Alert.AlertType.INFORMATION, "ShufflePix", "Готово");
            assertEquals(List.of("Гаразд"),
                    info.getDialogPane().getButtonTypes().stream().map(ButtonType::getText).toList());
            return null;
        });
    }

    @Test
    void projectSaveDialogExplainsLayerPreservationAndConvertsResults() throws Exception {
        onFx(() -> {
            TextInputDialog dialog = Dialogs.projectSaveDialog(null, "Ілюстрація");
            assertEquals("Зберегти проєкт", dialog.getTitle());
            assertEquals("Шари збережуться, і ви зможете продовжити редагування пізніше.", dialog.getHeaderText());
            List<ButtonType> buttons = dialog.getDialogPane().getButtonTypes();
            assertEquals(List.of("Зберегти", "Скасувати"),
                    buttons.stream().map(ButtonType::getText).toList());

            dialog.getEditor().setText("Нова назва");
            assertEquals("Нова назва", dialog.getResultConverter().call(buttons.get(0)));
            assertNull(dialog.getResultConverter().call(buttons.get(1)));
            return null;
        });
    }

    @Test
    void newImageDialogHighlightsInvalidDimensionsAndUsesCorrectedInput() throws Exception {
        onFx(() -> {
            NewImageDialog dialog = new NewImageDialog(null);
            GridPane grid = (GridPane) dialog.getDialogPane().getContent();
            Spinner<?> width = (Spinner<?>) grid.getChildren().get(1);
            Spinner<?> height = (Spinner<?>) grid.getChildren().get(3);
            Label hint = (Label) grid.getChildren().getLast();
            ButtonType createType = dialog.getDialogPane().getButtonTypes().getFirst();
            Button create = (Button) dialog.getDialogPane().lookupButton(createType);

            dialog.show();
            try {
                assertFalse(hint.isVisible());
                for (String invalid : List.of("", "0", "-1", "1.5", "abc", String.valueOf(Limits.MAX_CANVAS_SIZE + 1))) {
                    width.getEditor().setText(invalid);
                    width.commitValue();
                    create.fire();
                    assertTrue(dialog.isShowing());
                    assertEquals(invalid, width.getEditor().getText());
                    assertFalse(width.getStyle().isEmpty());
                    assertTrue(height.getStyle().isEmpty());
                    assertTrue(hint.isVisible());
                }

                height.getEditor().setText("0");
                width.getEditor().setText(String.valueOf(Limits.MAX_CANVAS_SIZE));
                assertTrue(width.getStyle().isEmpty());
                assertFalse(height.getStyle().isEmpty());
                assertTrue(hint.isVisible());
                height.getEditor().setText("1");
                assertFalse(hint.isVisible());
                create.fire();
                assertFalse(dialog.isShowing());
                assertEquals(new NewImageDialog.Result(Limits.MAX_CANVAS_SIZE, 1, Color.WHITE), dialog.getResult());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    @Test
    void newImageDialogUsesUkrainianColorButtonForCustomBackground() throws Exception {
        onFx(() -> {
            NewImageDialog dialog = new NewImageDialog(null);
            GridPane grid = (GridPane) dialog.getDialogPane().getContent();
            @SuppressWarnings("unchecked")
            ComboBox<String> background = (ComboBox<String>) grid.getChildren().get(5);
            ColorButton custom = assertInstanceOf(ColorButton.class, grid.getChildren().get(6));
            ButtonType createType = dialog.getDialogPane().getButtonTypes().getFirst();
            Button create = (Button) dialog.getDialogPane().lookupButton(createType);

            assertEquals("Колір фону", custom.getDialogTitle());
            assertTrue(custom.isDisabled());

            background.setValue("Довільний");
            assertFalse(custom.isDisabled());

            Color chosen = new Color(34, 177, 76, 200);
            custom.setValue(chosen);

            dialog.show();
            try {
                create.fire();
                assertFalse(dialog.isShowing());
                assertEquals(new NewImageDialog.Result(800, 600, chosen), dialog.getResult());
            } finally {
                dialog.close();
            }
            return null;
        });
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
