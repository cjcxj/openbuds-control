#!/usr/bin/env python3
"""Scratch audit for OpenBuds Control ProtocolCodec/ProtocolParser.

Builds frames from the RoseLink doc, compiles the two Java sources plus
CodecAudit.java, runs the harness and checks every emitted frame against
doc-derived expectations (plus structural checks for every frame).
"""
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SRC = ROOT.parent / "src" / "io" / "github" / "cjcxj" / "openbudscontrol"
OUT = ROOT / "out"
FRAMES = ROOT / "frames.txt"
RESULTS = ROOT / "results.txt"


def hx(s):
    return "".join(s.split()).upper()


def v2(body, seq=0):
    """Doc TX wrapper: FF SEQ LEN BODY CS AA, CS=sum(FF,SEQ,LEN,BODY)."""
    b = bytes.fromhex(hx(body))
    assert 1 <= len(b) <= 255
    prefix = bytes([0xFF, seq, len(b)]) + b
    return (prefix + bytes([sum(prefix) & 0xFF, 0xAA])).hex().upper()


def rx_v2(header, seq, body):
    """Doc RX frame: HEADER SEQ LTV... CS AA (no length byte)."""
    prefix = bytes([header, seq]) + body
    return prefix + bytes([sum(prefix) & 0xFF, 0xAA])


def zt_frame(group, op, payload):
    total = 10 + len(payload)
    b = bytearray([0x08, 0xEE, 0, 0, 0, group, op, total & 0xFF, (total >> 8) & 0xFF])
    b += payload
    b.append(sum(b) & 0xFF)
    return bytes(b)


def zt_report(group, op, payload):
    total = 10 + len(payload)
    b = bytearray([0x09, 0xFF, 0, 0, 1, group, op, total & 0xFF, (total >> 8) & 0xFF])
    b += payload
    b.append(sum(b) & 0xFF)
    return bytes(b)


GETTERS = ["getInfo", "getBattery", "getVersion", "getAnc", "getAncLevel", "getAudioLdac",
           "getEq", "getGameMode", "getTouch", "getEarDetection", "getAncTransLevel", "getDingLevel",
           "getConnectMul", "getAncList", "getKey"]

EXP = {}

# ------------------------------------------------------------------ F8
f8 = {k: None for k in GETTERS}
f8["getBattery"] = hx("00 27 01 00 01 01")
f8["getVersion"] = hx("00 27 01 00 01 02")
f8["getAnc"] = hx("00 27 01 00 01 0C")
f8["getAudioLdac"] = hx("00 27 01 00 01 0B")
f8["getEq"] = hx("00 27 01 00 01 04")
f8["getGameMode"] = hx("00 27 01 00 01 08")
f8["getTouch"] = hx("00 27 01 00 01 16")
f8["getEarDetection"] = hx("00 27 01 00 01 09")
f8["getAncLevel"] = hx("00 27 01 00 01 11")
f8["getAncTransLevel"] = hx("00 27 01 00 01 12")
f8["getDingLevel"] = hx("00 27 01 00 01 13")
f8["setNoiseMode=anc"] = hx("00 2C 01 00 01 01")
f8["setNoiseMode=trans"] = hx("00 2C 01 00 01 02")
f8["setNoiseMode=normal"] = hx("00 2C 01 00 01 03")
f8["setNoiseMode=wind"] = hx("00 2C 01 00 01 00")
f8["setCodec=aac"] = hx("00 2B 01 00 01 02")
f8["setCodec=ldac"] = hx("00 2B 01 00 01 01")
f8["setCodec=lhdc"] = hx("00 2B 01 00 01 03")
f8["setEq=hifi"] = hx("00 20 01 00 02 00 00")
f8["setEq=pop"] = hx("00 20 01 00 02 00 01")
f8["setEq=rock"] = hx("00 20 01 00 02 00 02")
f8["setEq=light"] = None
f8["setGame=on"] = hx("00 25 01 00 01 01")
f8["setGame=off"] = hx("00 25 01 00 01 00")
f8["setTouch=on"] = hx("00 33 01 00 01 01")
f8["setTouch=off"] = hx("00 33 01 00 01 00")
f8["setEarDetection=on"] = hx("00 26 01 00 01 01")
f8["setEarDetection=off"] = hx("00 26 01 00 01 00")
f8["setSpatial=on"] = None
f8["setSpatial=off"] = None
f8["setDual=on"] = None
f8["setDual=off"] = None
for lv, remap in zip(range(6), [2, 2, 2, 1, 4, 0]):  # clamp 1..5 then 1->2,3->1,5->0
    f8[f"setAncLevel={lv}"] = hx(f"00 30 01 00 01 {remap:02X}")
    f8[f"setTransLevel={lv}"] = hx(f"00 31 01 00 01 {remap:02X}")
for t, v in zip(range(5), [0, 1, 2, 3, 3]):  # clamp 0..3, F8 off=0
    f8[f"setFind={t}"] = hx(f"00 2A 01 00 01 {v:02X}")
for lv, v in zip(range(7), [1, 1, 2, 3, 4, 5, 5]):  # clamp 1..5
    f8[f"setDingLevel={lv}"] = hx(f"00 32 01 00 01 {v:02X}")
EXP["F8"] = f8

# ------------------------------------------------------------------ RS Common
rs = {k: None for k in GETTERS}
rs["getInfo"] = hx("FF 00 0F FA 01 07 08 09 0C 0D 0E 12 2A 2B 2C 2D 2E 33 AA")
rs["getBattery"] = rs["getInfo"]
rs["setNoiseMode=anc"] = hx("FF 00 02 09 01 AA")
rs["setNoiseMode=normal"] = hx("FF 00 02 09 02 AA")
rs["setNoiseMode=trans"] = hx("FF 00 02 09 03 AA")
rs["setNoiseMode=wind"] = hx("FF 00 02 09 04 AA")
rs["setCodec=aac"] = hx("FF 00 02 2B 00 AA")
rs["setCodec=ldac"] = hx("FF 00 02 2B 01 AA")
rs["setCodec=lhdc"] = hx("FF 00 02 2B 02 AA")
rs["setEq=hifi"] = hx("FF 00 02 2A 00 AA")
rs["setEq=pop"] = hx("FF 00 02 2A 01 AA")
rs["setEq=rock"] = hx("FF 00 02 2A 02 AA")
rs["setEq=light"] = None
rs["setGame=on"] = hx("FF 00 02 0E 01 AA")
rs["setGame=off"] = hx("FF 00 02 0E 00 AA")
rs["setTouch=on"] = hx("FF 00 02 07 00 AA")
rs["setTouch=off"] = hx("FF 00 02 07 01 AA")
rs["setEarDetection=on"] = hx("FF 00 02 08 00 AA")
rs["setEarDetection=off"] = hx("FF 00 02 08 01 AA")
rs["setSpatial=on"] = hx("FF 00 02 33 01 AA")
rs["setSpatial=off"] = hx("FF 00 02 33 00 AA")
rs["setDual=on"] = None
rs["setDual=off"] = None
for lv in range(6):
    v = max(1, min(5, lv))
    rs[f"setAncLevel={lv}"] = hx(f"FF 00 02 2C {v:02X} AA")
    rs[f"setTransLevel={lv}"] = hx(f"FF 00 02 2D {v:02X} AA")
for t in range(5):
    v = 4 if t == 0 else min(t, 3)
    rs[f"setFind={t}"] = hx(f"FF 00 02 2F {v:02X} AA")
for lv in range(7):
    v = max(1, min(5, lv))
    rs[f"setDingLevel={lv}"] = hx(f"FF 00 02 2E {v:02X} AA")
EXP["RS"] = rs

# ------------------------------------------------------------------ V2
V2_INFO = "FA 01 07 08 09 0C 0D 0E 12 2A 2B 2C 2D 2E 2F 31 32 33 36 37 38 39 3A 3B 3C 3D 3F 45 46 49"
rsv2 = {k: None for k in GETTERS}
rsv2["getInfo"] = v2(V2_INFO, 0)
rsv2["getBattery"] = v2(V2_INFO, 0)
rsv2["setNoiseMode=anc"] = v2("09 01")
rsv2["setNoiseMode=normal"] = v2("09 02")
rsv2["setNoiseMode=trans"] = v2("09 03")
rsv2["setNoiseMode=wind"] = v2("09 04")
rsv2["setCodec=aac"] = v2("2B 00")
rsv2["setCodec=ldac"] = v2("2B 01")
rsv2["setCodec=lhdc"] = v2("2B 02")
rsv2["setEq=hifi"] = v2("2A 00")
rsv2["setEq=pop"] = v2("2A 01")
rsv2["setEq=rock"] = v2("2A 02")
rsv2["setEq=light"] = v2("2A 03")
rsv2["setGame=on"] = v2("0E 01")
rsv2["setGame=off"] = v2("0E 00")
rsv2["setTouch=on"] = v2("07 00")
rsv2["setTouch=off"] = v2("07 01")
rsv2["setEarDetection=on"] = v2("08 00")
rsv2["setEarDetection=off"] = v2("08 01")
rsv2["setSpatial=on"] = v2("33 01")
rsv2["setSpatial=off"] = v2("33 00")
rsv2["setDual=on"] = v2("32 01")
rsv2["setDual=off"] = v2("32 00")
for lv in range(6):
    v = max(1, min(5, lv))
    rsv2[f"setAncLevel={lv}"] = v2(f"2C {v:02X}")
    rsv2[f"setTransLevel={lv}"] = v2(f"2D {v:02X}")
for t in range(5):
    v = 4 if t == 0 else min(t, 3)
    rsv2[f"setFind={t}"] = v2(f"2F {v:02X}")
for lv in range(7):
    v = max(0, min(5, lv))  # doc: V2 ding range 0..5
    rsv2[f"setDingLevel={lv}"] = v2(f"2E {v:02X}")
for i in range(3):
    rsv2[f"seqTest={i}"] = v2(V2_INFO, i)
EXP["RSV2"] = rsv2

# ------------------------------------------------------------------ ZT (base ZtSender + Zt231 snippets used by the codec)
zt = {k: None for k in GETTERS}
zt["getInfo"] = hx("08 EE 00 00 00 01 01 0A 00 02")
zt["getBattery"] = hx("08 EE 00 00 00 01 03 0A 00 04")
zt["getVersion"] = hx("08 EE 00 00 00 0D 01 0A 00 0E")
zt["getAnc"] = hx("08 EE 00 00 00 06 02 0A 00 08")
zt["getEq"] = hx("08 EE 00 00 00 02 01 0A 00 03")
zt["getGameMode"] = hx("08 EE 00 00 00 06 03 0A 00 09")
zt["getTouch"] = hx("08 EE 00 00 00 0A 01 0A 00 0B")
zt["getEarDetection"] = hx("08 EE 00 00 00 0C 01 0A 00 0D")
zt["getAncTransLevel"] = hx("08 EE 00 00 00 06 04 0A 00 0A")
zt["getAncLevel"] = hx("08 EE 00 00 00 06 07 0A 00 0D")
zt["getDingLevel"] = hx("08 EE 00 00 00 0E 03 0A 00 11")
zt["getConnectMul"] = hx("08 EE 00 00 00 08 02 0A 00 0A")
zt["getAudioLdac"] = hx("08 EE 00 00 00 08 01 0A 00 09")
zt["getAncList"] = hx("08 EE 00 00 00 06 05 0A 00 0B")
zt["getKey"] = hx("08 EE 00 00 00 04 01 0A 00 05")
zt["setNoiseMode=anc"] = hx("08 EE 00 00 00 06 82 0E 00 01 00 00 00 8D")
zt["setNoiseMode=normal"] = hx("08 EE 00 00 00 06 82 0E 00 00 01 00 00 8D")
zt["setNoiseMode=trans"] = hx("08 EE 00 00 00 06 82 0E 00 00 00 00 01 8D")
zt["setNoiseMode=wind"] = hx("08 EE 00 00 00 06 82 0E 00 00 00 01 00 8D")
zt["setCodec=aac"] = None
zt["setCodec=ldac"] = hx("08 EE 00 00 00 08 81 0B 00 01 8B")
zt["setCodec=lhdc"] = hx("08 EE 00 00 00 08 81 0B 00 02 8C")
zt["setEq=hifi"] = hx("08 EE 00 00 00 02 81 0B 00 00 84")
zt["setEq=pop"] = hx("08 EE 00 00 00 02 81 0B 00 01 85")
zt["setEq=rock"] = hx("08 EE 00 00 00 02 81 0B 00 02 86")
zt["setEq=light"] = hx("08 EE 00 00 00 02 81 0B 00 03 87")
zt["setGame=on"] = hx("08 EE 00 00 00 06 83 0B 00 00 8A")
zt["setGame=off"] = hx("08 EE 00 00 00 06 83 0B 00 01 8B")
zt["setTouch=on"] = hx("08 EE 00 00 00 0A 81 0B 00 00 8C")
zt["setTouch=off"] = hx("08 EE 00 00 00 0A 81 0B 00 01 8D")
zt["setEarDetection=on"] = hx("08 EE 00 00 00 0C 81 0B 00 00 8E")
zt["setEarDetection=off"] = hx("08 EE 00 00 00 0C 81 0B 00 01 8F")
zt["setSpatial=on"] = None
zt["setSpatial=off"] = None
zt["setDual=on"] = hx("08 EE 00 00 00 08 82 0B 00 01 8C")
zt["setDual=off"] = hx("08 EE 00 00 00 08 82 0B 00 00 8B")
for lv in range(6):
    zt[f"setAncLevel={lv}"] = None
    zt[f"setTransLevel={lv}"] = None
for t in range(5):
    zt[f"setFind={t}"] = None
for lv in range(7):
    zt[f"setDingLevel={lv}"] = None
EXP["ZT"] = zt

# ------------------------------------------------------------------ RX frames
frames = []


def add(profile, label, chunk1, chunk2=b""):
    frames.append(f"{profile}|{label}|{chunk1.hex().upper()}|{chunk2.hex().upper()}")


# RS Common / OpenFun verified battery example.
add("RS", "rs_battery", bytes.fromhex("DD 00 04 0C 40 3D 00 AA"))

# V2 battery, case bit7 set (must be masked by the parser).
add("RSV2", "v2_battery_ff", rx_v2(0xFF, 0x07, bytes.fromhex("04 0C C0 BD D7")))

# V2 frame with many LTVs, DD header, seq 0x80.
multi_body = b"".join(bytes.fromhex(x) for x in [
    "04 0C 40 3D 19",
    "02 2A 02",
    "02 09 01",
    "02 0E 01",
    "02 08 00",
    "02 07 00",
    "02 33 01",
    "02 32 01",
    "02 2C 03",
    "02 2D 04",
    "02 2E 05",
    "04 0D 31 2E 30",
    "03 FE 05 00",
])
add("RSV2", "v2_multi_ltv_dd", rx_v2(0xDD, 0x80, multi_body))

# V2 LTV value containing AA: the xxAA candidate must not split the frame.
add("RSV2", "v2_aa_in_value", rx_v2(0xFF, 0x01, bytes.fromhex("02 2A AA")))

# V2 legacy checksum path: CS only over byte[2..] (LTVs), not FF/SEQ.
legacy_body = bytes.fromhex("02 09 03 02 2A 01")
legacy = bytes([0xFF, 0x02]) + legacy_body + bytes([sum(legacy_body) & 0xFF, 0xAA])
add("RSV2", "v2_legacy_cs", legacy)

# V2 frame larger than 600 bytes (and 1024 bytes) to exercise the 4096 limit.
big_entry = bytes([255, 0x99]) + b"A" * 254
big_body = big_entry * 5
big_frame = rx_v2(0xFF, 0x10, big_body)
assert len(big_frame) == 1284
add("RSV2", "v2_large", big_frame)
add("RSV2", "v2_large_split", big_frame[:1100], big_frame[1100:])

# V2 TX getInfo example from doc section 5.1 (seq 0).
assert v2(V2_INFO, 0) == hx("FF 00 1E FA 01 07 08 09 0C 0D 0E 12 2A 2B 2C 2D 2E 2F 31 32 33 36 37 38 39 3A 3B 3C 3D 3F 45 46 49 E9 AA")

# F8 battery frame split right after its first header byte.
f8_frame = bytes.fromhex("00 27 01 00 01 01 00 C5 3D 19")
add("F8", "f8_battery_split", f8_frame[:1], f8_frame[1:])

# ZT 0101 battery (real report header 09 FF 00 00 01), then garbage 00 + split 09
# header of a 0103 single-battery frame.
zt_0101 = zt_report(0x01, 0x01, bytes([0x00, 0x00, 0x41, 0x3D, 0x01, 0x00, 0x19]))
zt_0103 = zt_report(0x01, 0x03, bytes([0x28]))
add("ZT", "zt_0101_then_0103_split", zt_0101 + bytes.fromhex("00 09"), zt_0103[1:])

# ZT frame with a broken checksum must be dropped.
bad = bytearray(zt_0101)
bad[-1] ^= 0x01
add("ZT", "zt_bad_checksum", bytes(bad))

FRAMES.write_text("\n".join(frames) + "\n", encoding="utf-8")

# ------------------------------------------------------------------ run Java
OUT.mkdir(exist_ok=True)
javac = shutil.which("javac") or r"C:\Program Files\Common Files\Oracle\Java\javapath\javac.exe"
java = shutil.which("java") or r"C:\Program Files\Common Files\Oracle\Java\javapath\java.exe"
subprocess.run([javac, "-encoding", "UTF-8", "-d", str(OUT),
                str(SRC / "ProtocolCodec.java"), str(SRC / "ProtocolParser.java"),
                str(SRC / "LegacyReceiver.java"), str(ROOT / "CodecAudit.java")], check=True)
subprocess.run([java, "-Dfile.encoding=UTF-8", "-cp", str(OUT), "CodecAudit",
                str(FRAMES), str(RESULTS)], check=True)

# ------------------------------------------------------------------ checks
errors = []
codec_count = 0
parse_count = 0
seen = {p: set() for p in EXP}


def check_frame(profile, label, h):
    b = bytes.fromhex(h)
    if profile == "F8":
        if not (len(b) >= 6 and b[0] in (0x00, 0x02) and b[2] == 0x01 and b[3] == 0x00
                and b[4] == len(b) - 5):
            raise AssertionError(f"bad F8 frame {label}: {h}")
    elif profile == "RS":
        if not (len(b) >= 4 and b[0] == 0xFF and b[1] == 0x00 and b[-1] == 0xAA
                and b[2] == len(b) - 4):
            raise AssertionError(f"bad RS frame {label}: {h}")
    elif profile == "RSV2":
        if len(b) < 5 or b[0] != 0xFF or b[-1] != 0xAA or b[2] != len(b) - 5:
            raise AssertionError(f"bad V2 frame {label}: {h}")
        cs_idx = len(b) - 2
        if sum(b[:cs_idx]) & 0xFF != b[cs_idx]:
            raise AssertionError(f"bad V2 checksum {label}: {h}")
    elif profile == "ZT":
        total = b[7] | (b[8] << 8)
        if not (len(b) >= 10 and b[0] == 0x08 and b[1] == 0xEE and total == len(b)
                and sum(b[:-1]) & 0xFF == b[-1]):
            raise AssertionError(f"bad ZT frame {label}: {h}")


PARSE_ACTUAL = {}
for line in RESULTS.read_text(encoding="utf-8").splitlines():
    parts = line.split("|")
    if parts[0] == "CODEC":
        _, profile, label, val = parts
        codec_count += 1
        if label not in EXP[profile]:
            errors.append(f"unexpected CODEC label {profile} {label}")
            continue
        seen[profile].add(label)
        exp = EXP[profile][label]
        if exp is None:
            if val != "NULL":
                errors.append(f"{profile} {label}: expected NULL, got {val}")
        else:
            if val != exp:
                errors.append(f"{profile} {label}: expected {exp}, got {val}")
            try:
                check_frame(profile, label, val)
            except AssertionError as exc:
                errors.append(str(exc))
    elif parts[0] == "PARSE":
        parse_count += 1
        _, profile, label, state_str, msg_str = parts
        state = dict(kv.split("=", 1) for kv in state_str.split(";"))
        msg_count = int(msg_str.split("=")[1])
        # filled in below
        PARSE_ACTUAL[(profile, label)] = (state, msg_count)
    else:
        errors.append("unexpected result line: " + line)

for p, labels in EXP.items():
    missing = sorted(set(labels) - seen[p])
    if missing:
        errors.append(f"{p}: missing CODEC outputs {missing}")

# Parse expectations (string form matches Java's State.toString layout used by the harness).
DEFAULT = dict(left="-1", right="-1", case="-1", lc="false", rc="false", mode="null",
               codec="null", eq="null", version="null", game="null", detection="null",
               touch="null", spatial="null", dual="null", anc="-1", trans="-1", ding="-1")

PARSE_EXP = {
    ("RS", "rs_battery"): ({}, 1),
    ("RSV2", "v2_battery_ff"): (dict(left="64", right="61", case="87", lc="true", rc="true"), 1),
    ("RSV2", "v2_multi_ltv_dd"): (dict(left="64", right="61", case="25", lc="false", rc="false",
                                       mode="anc", eq="rock", game="true", detection="true",
                                       touch="true", spatial="true", dual="true", anc="3",
                                       trans="4", ding="5", version="1.0"), 13),
    ("RSV2", "v2_aa_in_value"): (dict(eq="eq_170"), 1),
    ("RSV2", "v2_legacy_cs"): (dict(mode="trans", eq="pop"), 2),
    ("RSV2", "v2_large"): ({}, 5),
    ("RSV2", "v2_large_split"): ({}, 5),
    ("F8", "f8_battery_split"): (dict(left="69", right="61", case="25", lc="true", rc="false"), 1),
    ("ZT", "zt_0101_then_0103_split"): (dict(left="-1", right="-1", case="40", lc="false", rc="false"), 2),
    ("ZT", "zt_bad_checksum"): ({}, 0),
}
PARSE_EXP[("RS", "rs_battery")][0].update(left="64", right="61", case="0", lc="false", rc="false")

for key, (fields, msg_count) in PARSE_EXP.items():
    if key not in PARSE_ACTUAL:
        errors.append(f"missing PARSE result {key}")
        continue
    state, actual_msgs = PARSE_ACTUAL[key]
    if actual_msgs != msg_count:
        errors.append(f"{key}: msgCount expected {msg_count}, got {actual_msgs}")
    for name, exp_val in fields.items():
        if state.get(name) != exp_val:
            errors.append(f"{key}: {name} expected {exp_val}, got {state.get(name)}")

for key in PARSE_ACTUAL:
    if key not in PARSE_EXP:
        errors.append(f"unexpected PARSE result {key}")

print(f"frames={len(frames)} codec_outputs={codec_count} parse_results={parse_count}")
if errors:
    print(f"FAIL ({len(errors)})")
    for e in errors:
        print("  " + e)
    sys.exit(1)
print("OK: all codec frames match doc-derived expectations; parser checks passed")
