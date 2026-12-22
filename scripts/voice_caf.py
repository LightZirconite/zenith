#!/usr/bin/env python3
"""Puts Zenith's voice (sounds/voice/*.ogg) into the container iPhones read: Opus in CAF.

    python3 scripts/voice_caf.py [destination]

The sound itself is copied, not encoded again. Run before xcodegen (ios/project.yml bundles
ios/voice). Nothing but Python is needed, so the iOS build installs nothing for it.
"""
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RATE = 48_000


def packets(ogg):
    """The packets of an Ogg file in order, and the position of its last sample."""
    out, part, at, last = [], b"", 0, 0
    while at < len(ogg):
        assert ogg[at:at + 4] == b"OggS"
        granule, = struct.unpack_from("<q", ogg, at + 6)
        lacing = ogg[at + 27:at + 27 + ogg[at + 26]]
        body = at + 27 + len(lacing)
        for size in lacing:
            part += ogg[body:body + size]
            body += size
            if size < 255:
                out.append(part)
                part = b""
        if granule >= 0:
            last = granule
        at = body
    return out, last


def frames(packet):
    """Samples of an Opus packet at 48 kHz (RFC 6716, 3.1)."""
    config, code = packet[0] >> 3, packet[0] & 3
    if config < 12:
        each = (480, 960, 1920, 2880)[config & 3]
    elif config < 16:
        each = (480, 960)[config & 1]
    else:
        each = (120, 240, 480, 960)[config & 3]
    return each * (1 if code == 0 else 2 if code < 3 else packet[1] & 63)


def varint(n):
    out = [n & 127]
    while n := n >> 7:
        out.append(n & 127 | 128)
    return bytes(reversed(out))


def caf(ogg):
    (head, _tags, *sound), last = packets(ogg)
    assert head[:8] == b"OpusHead" and head[9] == 1, "one channel expected"
    skip, = struct.unpack_from("<H", head, 10)
    each = frames(sound[0])
    assert all(frames(p) == each for p in sound)
    total = each * len(sound)
    valid = last - skip
    table = struct.pack(">qqii", len(sound), valid, skip, total - skip - valid) + b"".join(varint(len(p)) for p in sound)
    data = struct.pack(">I", 0) + b"".join(sound)

    def chunk(kind, body):
        return kind + struct.pack(">q", len(body)) + body

    return (
        struct.pack(">4sHH", b"caff", 1, 0)
        + chunk(b"desc", struct.pack(">d4sIIIII", RATE, b"opus", 0, 0, each, 1, 0))
        + chunk(b"pakt", table)
        + chunk(b"data", data)
    )


def main():
    to = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "ios" / "voice"
    to.mkdir(parents=True, exist_ok=True)
    clips = sorted((ROOT / "sounds" / "voice").glob("*.ogg"))
    for clip in clips:
        (to / f"{clip.stem}.caf").write_bytes(caf(clip.read_bytes()))
    print(f"{len(clips)} clips in {to}")


if __name__ == "__main__":
    main()
