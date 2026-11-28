"""Check target-compiler stack frames, not source text or host ABI.

Build with PLATFORMIO_BUILD_FLAGS='-std=gnu++17 -fstack-usage', then pass
.pio/build/esp32doit-devkit-v1/src/dock_network.cpp.su to this script.
The 16 KiB task also needs HTTP/TLS stack: application frames may not each
consume a large body buffer. This guard catches the 8193-byte RPC retry copy.
It does not measure the runtime high-water mark or library call-chain peak.
"""
import pathlib
import sys

FRAME_LIMIT = 4096


def check(path):
    frames = []
    for line in path.read_text(encoding="utf-8").splitlines():
        columns = line.split("\t")
        if len(columns) != 3 or "dock_network.cpp:" not in columns[0]:
            continue
        function, size, kind = columns
        size = int(size)
        if kind != "static" or size > FRAME_LIMIT:
            raise AssertionError(f"Network frame exceeds budget: {function}: {size} bytes ({kind})")
        frames.append((size, function))
    if not frames:
        raise AssertionError("No target network frames found; build with -fstack-usage")
    largest, function = max(frames)
    print(f"PASS target network stack: {len(frames)} static application frames, largest {largest}/{FRAME_LIMIT} bytes: {function}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("Usage: python test/network_stack_test.py <target dock_network.cpp.su>")
    check(pathlib.Path(sys.argv[1]))
