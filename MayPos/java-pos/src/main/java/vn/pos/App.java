package vn.pos;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import vn.pos.ui.PosWindow;

public final class App extends Application {
    private PosWindow window;

    @Override public void start(Stage stage) {
        try {
            window = new PosWindow(stage, Config.load());
            window.show();
            System.out.println("May POS: JavaFX window opened; awaiting private sign-in.");
        } catch (Exception failure) {
            Alert error = new Alert(Alert.AlertType.ERROR);
            error.setTitle("Không thể mở May POS");
            error.setHeaderText("Kiểm tra cấu hình và JDK 21");
            error.setContentText(failure.getMessage());
            error.showAndWait();
            Platform.exit();
        }
    }

    @Override public void stop() {
        if (window != null) window.close();
    }
}
