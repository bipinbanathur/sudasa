package com.base13.sudasa.app;

import java.io.IOException;
import java.nio.file.Files;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import com.base13.sudasa.core.AppContext;
import com.base13.sudasa.core.AppPaths;

public final class Main extends Application {

    private static final Logger LOG = Logger.getLogger(Main.class.getName());
    private AppContext context;
    private MainWindow window;

    public static void main(String[] args) { launch(args); }

    @Override public void start(Stage stage) {
        AppPaths paths = AppPaths.resolve();
        try {
            startLogging(paths);
            context = new AppContext(paths);
            window = new MainWindow(context, getHostServices()::showDocument);
            Scene scene = new Scene(window.root(), 1240, 780);
            window.attach(scene);
            stage.setScene(scene);
            stage.setTitle("SuDasa");
            stage.getIcons().add(new Image(Main.class.getResourceAsStream("icon.png")));
            stage.setMinWidth(760);
            stage.setMinHeight(480);
            stage.setOnCloseRequest(e -> { if (!window.readyToClose()) e.consume(); });
            stage.show();
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "SuDasa could not start", e);
            Dialogs.error("SuDasa could not start", e);
            javafx.application.Platform.exit();
        }
    }

    @Override public void stop() throws Exception { 
        if (window != null) window.stopWork();
        if (context != null) context.close();
    }

    private static void startLogging(AppPaths paths) throws IOException {
        Files.createDirectories(paths.logs());
        FileHandler file = new FileHandler(paths.logs().resolve("sudasa-%g.log").toString().replace('\\', '/'), 1_000_000, 3, true);
        file.setFormatter(new SimpleFormatter());
        Logger.getLogger("com.base13.sudasa").addHandler(file);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> LOG.log(Level.SEVERE, "Unexpected error", e));
    }
}
