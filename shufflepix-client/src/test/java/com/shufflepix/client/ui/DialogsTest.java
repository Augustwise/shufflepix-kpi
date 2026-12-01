package com.shufflepix.client.ui;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
