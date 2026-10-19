package vn.pos.serial;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UartProtocolTest {
    @Test void standardCrcAndLittleEndianUnsignedSequence() {
        byte[] vector = "123456789".getBytes(StandardCharsets.US_ASCII);
        assertEquals(0x29b1, UartProtocol.crc(vector, 0, vector.length));
        byte[] encoded = UartProtocol.encode(UartProtocol.ACK, 0xfedcba98L, new byte[0]);
        assertArrayEquals(new byte[]{(byte) 0x98, (byte) 0xba, (byte) 0xdc, (byte) 0xfe}, Arrays.copyOfRange(encoded, 4, 8));
        List<UartProtocol.Frame> result = new ArrayList<>();
        new UartProtocol.Decoder(result::add).feed(encoded, encoded.length, 0);
        assertEquals(0xfedcba98L, result.getFirst().sequence());
        assertEquals(1, result.getFirst().version());
        assertEquals(UartProtocol.ACK, result.getFirst().type());
    }

    @Test void everyFragmentBoundaryAndConcatenatedFrames() {
        byte[] payload = "Đơn Cà phê sữa".getBytes(StandardCharsets.UTF_8);
        byte[] first = UartProtocol.encode(UartProtocol.SCREEN, 7, payload);
        byte[] second = UartProtocol.encode(UartProtocol.ACK, 8, new byte[0]);
        for (int cut = 0; cut <= first.length; cut++) {
            List<UartProtocol.Frame> result = new ArrayList<>();
            var decoder = new UartProtocol.Decoder(result::add);
            decoder.feed(Arrays.copyOfRange(first, 0, cut), cut, 10);
            byte[] rest = concat(Arrays.copyOfRange(first, cut, first.length), second);
            decoder.feed(rest, rest.length, 20);
            assertEquals(2, result.size(), "cut " + cut);
            assertArrayEquals(payload, result.getFirst().payload());
            assertEquals(8, result.getLast().sequence());
        }
    }

    @Test void corruptCrcAndOversizeHeaderRecoverToFollowingFrame() {
        byte[] bad = UartProtocol.encode(UartProtocol.SCREEN, 1, new byte[]{0, 10, (byte) 0xa5, 0x5a});
        bad[bad.length - 1] ^= 1;
        byte[] tooLong = {(byte) 0xa5, 0x5a, 1, 1, 0, 0, 0, 0, 1, 0x10};
        byte[] good = UartProtocol.encode(UartProtocol.ACK, 99, new byte[0]);
        List<UartProtocol.Frame> result = new ArrayList<>();
        var decoder = new UartProtocol.Decoder(result::add);
        byte[] input = concat(bad, tooLong, good);
        decoder.feed(input, input.length, 1);
        assertEquals(1, result.size());
        assertEquals(99, result.getFirst().sequence());
    }

    @Test void inactivityTimeoutDiscardsPartialAndRescansBufferedSync() {
        List<UartProtocol.Frame> result = new ArrayList<>();
        var decoder = new UartProtocol.Decoder(result::add);
        byte[] partial = {(byte) 0xa5, 0x5a, 1, 1, 0, 0, 0, 0, (byte) 0xff, 0x0f};
        byte[] good = UartProtocol.encode(UartProtocol.ACK, 42, new byte[0]);
        byte[] input = concat(partial, good);
        decoder.feed(input, input.length, 0);
        assertTrue(result.isEmpty());
        decoder.expire(501);
        assertEquals(42, result.getFirst().sequence());
    }

    @Test void ongoingBytesResetInactivityEvenWhenWholeFrameTakesMoreThan500ms() {
        List<UartProtocol.Frame> result = new ArrayList<>();
        var decoder = new UartProtocol.Decoder(result::add);
        byte[] frame = UartProtocol.encode(UartProtocol.SCREEN, 12, new byte[100]);
        for (int i = 0; i < frame.length; i++) decoder.feed(new byte[]{frame[i]}, 1, i * 100L);
        assertEquals(1, result.size());
    }

    @Test void maximumPayloadAndEncoderLimit() {
        byte[] payload = new byte[4096];
        Arrays.fill(payload, (byte) 0x55);
        byte[] encoded = UartProtocol.encode(UartProtocol.SCREEN, 1, payload);
        List<UartProtocol.Frame> result = new ArrayList<>();
        new UartProtocol.Decoder(result::add).feed(encoded, encoded.length, 0);
        assertArrayEquals(payload, result.getFirst().payload());
        assertThrows(IllegalArgumentException.class, () -> UartProtocol.encode(1, 1, new byte[4097]));
    }

    private static byte[] concat(byte[]... arrays) {
        int length = Arrays.stream(arrays).mapToInt(a -> a.length).sum();
        byte[] result = new byte[length];
        int position = 0;
        for (byte[] array : arrays) { System.arraycopy(array, 0, result, position, array.length); position += array.length; }
        return result;
    }
}
