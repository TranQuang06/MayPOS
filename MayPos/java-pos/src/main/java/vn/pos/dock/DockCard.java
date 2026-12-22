package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** A per-card cloud observation; pickup proof is scoped to the current CAP. */
public record DockCard(int cardId, String billId, UUID activeCapId, boolean needsCheck,
                       String present, Boolean rfOnline, String alarm, boolean servoBusy,
                       boolean servoCalibrated, Long ageUs, long requestStartNanos, String fault, UUID lastReturnCapId,
                       UUID pickedUpCapId) {
    private static final long FRESH_US = 5_000_000;

    public static DockCard read(JsonNode row, long requestStartNanos) {
        int id = row.path("card_id").asInt();
        if (id != 1 && id != 2) throw new IllegalArgumentException("Invalid dock card");
        if (!row.path("servo_busy").isBoolean()) throw new IllegalArgumentException("Missing servo state");
        JsonNode age = row.path("age_us");
        return new DockCard(id, nullable(row, "current_bill_id"), uuid(row, "active_cap_command_id"),
                row.path("needs_check").asBoolean(), row.path("present").asText("UNKNOWN"),
                row.hasNonNull("rf_online") ? row.get("rf_online").booleanValue() : null,
                row.path("alarm").asText("UNKNOWN"), row.path("servo_busy").asBoolean(),
                row.path("servo_calibrated").asBoolean(),
                age.isIntegralNumber() && age.canConvertToLong() ? age.longValue() : null, requestStartNanos,
                nullable(row, "fault"), uuid(row, "last_return_cap_id"), uuid(row, "picked_up_cap_id"));
    }

    private static String nullable(JsonNode row, String key) {
        return row.hasNonNull(key) ? row.get(key).asText() : null;
    }
    private static UUID uuid(JsonNode row, String key) {
        String value = nullable(row, key);
        return value == null ? null : UUID.fromString(value);
    }
    public boolean pickedUp() {
        return activeCapId != null && activeCapId.equals(pickedUpCapId);
    }
    /** A future server timestamp is invalid for this entire sample, not a countdown to freshness. */
    public boolean fresh(long nowNanos) {
        return ageUs != null && ageUs >= 0 && ageUs <= FRESH_US
                && nowNanos - requestStartNanos <= (FRESH_US - ageUs) * 1_000;
    }
    /** Whole seconds for display after ruling out missing/negative age. Split before adding to avoid overflow. */
    long ageSeconds(long nowNanos) {
        long elapsedUs = (nowNanos - requestStartNanos) / 1_000;
        return ageUs / 1_000_000 + (ageUs % 1_000_000 + elapsedUs) / 1_000_000;
    }
    public boolean available(long now) {
        return fresh(now) && "PRESENT".equals(present) && Boolean.TRUE.equals(rfOnline)
                && "OFF".equals(alarm) && !servoBusy && servoCalibrated
                && billId == null && activeCapId == null && !needsCheck;
    }
    public boolean canConfirm(long now) {
        return fresh(now) && "PRESENT".equals(present) && "OFF".equals(alarm) && !servoBusy;
    }
}
