package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** A per-card cloud observation; pickup proof is scoped to the current CAP. */
public record DockCard(int cardId, String billId, UUID activeCapId, boolean needsCheck,
                       String present, Boolean rfOnline, String alarm, boolean servoBusy,
                       boolean servoCalibrated, Instant seen, String fault, UUID lastReturnCapId,
                       UUID pickedUpCapId) {
    public static DockCard read(JsonNode row) {
        int id = row.path("card_id").asInt();
        if (id != 1 && id != 2) throw new IllegalArgumentException("Invalid dock card");
        return new DockCard(id, nullable(row, "current_bill_id"), uuid(row, "active_cap_command_id"),
                row.path("needs_check").asBoolean(), row.path("present").asText("UNKNOWN"),
                row.hasNonNull("rf_online") ? row.get("rf_online").booleanValue() : null,
                row.path("alarm").asText("UNKNOWN"), row.path("servo_busy").asBoolean(),
                row.path("servo_calibrated").asBoolean(), instant(row, "last_seen_at"),
                nullable(row, "fault"), uuid(row, "last_return_cap_id"), uuid(row, "picked_up_cap_id"));
    }

    private static String nullable(JsonNode row, String key) {
        return row.hasNonNull(key) ? row.get(key).asText() : null;
    }
    private static UUID uuid(JsonNode row, String key) {
        String value = nullable(row, key);
        return value == null ? null : UUID.fromString(value);
    }
    private static Instant instant(JsonNode row, String key) {
        String value = nullable(row, key);
        return value == null ? null : Instant.parse(value);
    }
    public boolean pickedUp() {
        return activeCapId != null && activeCapId.equals(pickedUpCapId);
    }
    public boolean fresh(Instant now) {
        return seen != null && !seen.isAfter(now) && Duration.between(seen, now).compareTo(Duration.ofSeconds(5)) <= 0;
    }
    public boolean available(Instant now) {
        return fresh(now) && "PRESENT".equals(present) && Boolean.TRUE.equals(rfOnline)
                && "OFF".equals(alarm) && !servoBusy && servoCalibrated
                && billId == null && activeCapId == null && !needsCheck;
    }
    public boolean canConfirm(Instant now) {
        return fresh(now) && "PRESENT".equals(present) && "OFF".equals(alarm) && !servoBusy;
    }
}
