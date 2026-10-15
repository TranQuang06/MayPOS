package vn.pos;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Public project settings only; passwords and Auth sessions never belong here. */
public record Config(URI url, String publishableKey, String posEmail, String adminEmail,
                     Path dataDirectory) {
    public Config {
        if (url == null || !"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null
                || url.getUserInfo() != null || url.getQuery() != null || url.getFragment() != null
                || (!url.getPath().isEmpty() && !url.getPath().equals("/"))) {
            throw new IllegalArgumentException("Supabase URL phải là địa chỉ HTTPS gốc của project.");
        }
        url = URI.create(url.toString().replaceAll("/+$", ""));
        if (publishableKey == null || !publishableKey.startsWith("sb_publishable_")
                || publishableKey.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Chỉ sử dụng Supabase publishable key, không dùng secret/service_role.");
        }
        if (posEmail == null || posEmail.isBlank() || adminEmail == null || adminEmail.isBlank()
                || posEmail.equalsIgnoreCase(adminEmail)) {
            throw new IllegalArgumentException("Cấu hình email thu ngân và quản trị phải khác nhau.");
        }
        dataDirectory = dataDirectory.toAbsolutePath().normalize();
    }

    public static Config load() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode settings;
        String explicit = System.getProperty("pos.config");
        Path file = null;
        if (explicit != null && !explicit.isBlank()) {
            file = Path.of(explicit);
            if (!Files.isRegularFile(file)) throw new IOException("Không tìm thấy cấu hình: " + file);
        } else {
            for (Path candidate : List.of(Path.of("..", "supabase", "client-config.json"),
                    Path.of("supabase", "client-config.json"), Path.of("MayPos", "supabase", "client-config.json"))) {
                if (Files.isRegularFile(candidate)) { file = candidate; break; }
            }
        }
        if (file != null) {
            settings = mapper.readTree(file.toFile());
        } else {
            try (InputStream stream = Config.class.getResourceAsStream("/public-config.json")) {
                if (stream == null) throw new IOException("Thiếu cấu hình công khai Supabase.");
                settings = mapper.readTree(stream);
            }
        }
        String base = override("POS_SUPABASE_URL", settings.path("supabaseUrl").asText());
        String key = override("POS_SUPABASE_KEY", settings.path("publishableKey").asText());
        String data = override("POS_DATA_DIR", Path.of(System.getProperty("user.home"), ".maypos").toString());
        return new Config(URI.create(base), key, settings.path("accounts").path("pos").asText(),
                settings.path("accounts").path("admin").asText(), Path.of(data));
    }

    private static String override(String variable, String fallback) {
        String value = System.getenv(variable);
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
