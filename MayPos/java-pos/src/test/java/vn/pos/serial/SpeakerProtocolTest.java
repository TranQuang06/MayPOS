package vn.pos.serial;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SpeakerProtocolTest {
    @Test void invalidAccountNumbersCannotBeSentOrSilentlyNormalized() {
        for (String account : java.util.List.of(UUID.randomUUID().toString(), "", " ", "1-2-3", "+123",
                "00012a", " 000012345678", "000012345678 ", "１２３", "1".repeat(65))) {
            ObjectNode config = SpeakerProtocol.frame("CONFIG_SEPAY", UUID.randomUUID().toString())
                    .put("account_number", account).put("token", "fixture").put("save", true);
            assertThrows(IllegalArgumentException.class, () -> SpeakerProtocol.encode(config));
        }
        ObjectNode config = SpeakerProtocol.frame("CONFIG_SEPAY", UUID.randomUUID().toString()).put("token", "fixture");
        assertThrows(IllegalArgumentException.class, () -> SpeakerProtocol.encode(config));
        config.put("account_number", 12345678);
        assertThrows(IllegalArgumentException.class, () -> SpeakerProtocol.encode(config));
    }

    @Test void accountNumbersRoundTripAsExactStringsIncludingLeadingZeros() {
        var frames = new ArrayList<ObjectNode>(); var bad = new AtomicInteger();
        var decoder = new SpeakerProtocol.Decoder(frames::add, bad::incrementAndGet);
        for (String account : java.util.List.of("000012345678", "88994")) {
            ObjectNode config = SpeakerProtocol.frame("CONFIG_SEPAY", UUID.randomUUID().toString())
                    .put("account_number", account).put("token", "fixture").put("save", true);
            byte[] wire = SpeakerProtocol.encode(config); decoder.feed(wire, wire.length);
            assertEquals(config, frames.getLast());
            assertEquals(account, SpeakerProtocol.accountNumber(frames.getLast()));
            assertEquals(2, frames.getLast().path("v").intValue());
        }
        assertEquals(0, bad.get()); assertEquals(2, frames.size());
    }


    @Test void bytewiseVietnameseAndBootNoiseRecoverAtLf() {
        var frames = new ArrayList<ObjectNode>(); var bad = new AtomicInteger();
        var decoder = new SpeakerProtocol.Decoder(frames::add, bad::incrementAndGet);
        byte[] chatter = "rst:0x1 (POWERON_RESET)\n".getBytes(StandardCharsets.UTF_8); decoder.feed(chatter, chatter.length);
        ObjectNode event = SpeakerProtocol.frame("TRANSACTION", UUID.randomUUID().toString())
                .put("transaction_id", "18446744073709551615").put("content", "Đã nhận");
        byte[] wire = SpeakerProtocol.encode(event);
        for (byte b : wire) decoder.feed(new byte[]{b}, 1);
        assertEquals(1, bad.get()); assertEquals(java.util.List.of(event), frames);
    }

    @Test void oversizeAndMalformedUtf8NeverExecuteAndNextLineStillDecodes() {
        var frames = new ArrayList<ObjectNode>(); var bad = new AtomicInteger();
        var decoder = new SpeakerProtocol.Decoder(frames::add, bad::incrementAndGet);
        byte[] excess = new byte[SpeakerProtocol.MAX_FRAME + 100]; Arrays.fill(excess, (byte) 'x'); decoder.feed(excess, excess.length);
        assertTrue(frames.isEmpty()); decoder.feed(new byte[]{'\n', (byte) 0xc3, (byte) 0x28, '\n'}, 4);
        ObjectNode valid = SpeakerProtocol.frame("STATUS", UUID.randomUUID().toString()); byte[] wire = SpeakerProtocol.encode(valid); decoder.feed(wire, wire.length);
        assertEquals(2, bad.get()); assertEquals(java.util.List.of(valid), frames);
    }

    @Test void duplicateKeysNestedPayloadAndUnsupportedVersionsAreRejected() {
        var frames = new ArrayList<ObjectNode>(); var bad = new AtomicInteger();
        var decoder = new SpeakerProtocol.Decoder(frames::add, bad::incrementAndGet);
        ObjectNode valid = SpeakerProtocol.frame("STATUS", UUID.randomUUID().toString());
        String raw = new String(SpeakerProtocol.encode(valid), StandardCharsets.UTF_8).strip();
        for (String input : java.util.List.of(raw.replace("\"v\":2", "\"v\":2,\"v\":2"),
                raw.replace("\"v\":2", "\"v\":1"), raw.substring(0, raw.length() - 1) + ",\"payload\":{}}")) {
            byte[] bytes = (input + "\n").getBytes(StandardCharsets.UTF_8); decoder.feed(bytes, bytes.length);
        }
        assertEquals(3, bad.get()); assertTrue(frames.isEmpty());
    }
}
