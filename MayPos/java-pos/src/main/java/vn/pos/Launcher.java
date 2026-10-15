package vn.pos;

import javafx.application.Application;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;

/** A plain Java entry point keeps the CLI probe from starting JavaFX's event thread. */
public final class Launcher {
    private Launcher() { }

    public static void main(String[] args) throws Exception {
        if (Arrays.asList(args).contains("--check-config")) {
            Config config = Config.load();
            try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()) {
                HttpRequest request = HttpRequest.newBuilder(config.url().resolve("/auth/v1/health"))
                        .timeout(Duration.ofSeconds(15)).header("apikey", config.publishableKey()).GET().build();
                int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
                System.out.println("Supabase Auth health HTTP " + status + " - " + config.url());
                if (status != 200) throw new IllegalStateException("Supabase Auth health probe failed.");
                System.out.println("PASS: Public configuration and project response. Authenticated RPC/Realtime not checked.");
            }
            return;
        }
        Application.launch(App.class, args);
    }
}
