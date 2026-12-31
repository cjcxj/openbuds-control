"""Verify and package the offline OpenBuds Control source release.

The source archive manifest is exactly ``git ls-files -z --cached``.  The
script does not contact the network and never modifies the Git index.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import posixpath
import re
import shutil
import stat
import subprocess
import sys
import urllib.parse
import xml.etree.ElementTree as ET
from pathlib import Path, PurePosixPath
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parents[1]

EXPECTED_PACKAGE = "io.github.cjcxj.openbudscontrol"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
ALLOWED_PERMISSIONS = {
    "android.permission.RECORD_AUDIO",
    "android.permission.BLUETOOTH_SCAN",
    "android.permission.BLUETOOTH_CONNECT",
    "android.permission.BLUETOOTH",
    "android.permission.BLUETOOTH_ADMIN",
    "android.permission.ACCESS_FINE_LOCATION",
}
LEGACY_MAX_SDK_30 = {
    "android.permission.BLUETOOTH",
    "android.permission.BLUETOOTH_ADMIN",
    "android.permission.ACCESS_FINE_LOCATION",
}
NETWORK_PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_NETWORK_STATE",
    "android.permission.CHANGE_WIFI_STATE",
}
REQUIRED_TRACKED = {"AndroidManifest.xml", "LICENSE", "README.md"}
REQUIRED_DEX_CLASSES = ("MainActivity", "EarbudArt", "AboutPage", "ProtocolCodec")

FORBIDDEN_SEGMENT = re.compile(
    r"(?i)^(?:\.git|\.gradle|\.idea|\.vscode|__pycache__|build|out|out[-_].*|"
    r"apk_lt_.*|decompiled.*|jadx.*|smali.*)$"
)
FORBIDDEN_TEXT_EXTENSIONS = {
    ".apk", ".aab", ".idsig", ".zip", ".aar", ".so", ".jar", ".class",
    ".dex", ".odex", ".vdex", ".keystore", ".jks", ".p12", ".pfx", ".pem",
    ".key", ".ufw", ".bin", ".img", ".hex", ".elf", ".webp",
}
FORBIDDEN_BASENAMES = {"local.properties", "jieli-license"}
IMAGE_EXTENSIONS = {".png", ".jpg", ".jpeg", ".gif", ".bmp", ".webp", ".ico"}

# Maintainable, generalized detectors: no real device address or local user path
# is embedded in this file.
MAC_RE = re.compile(r"(?i)(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])")
PRIVATE_IP_RE = re.compile(
    r"(?<![0-9])(?:192\.168|10\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01]))\.\d{1,3}\.\d{1,3}(?![0-9])"
)
MACHINE_PATH_RE = re.compile(
    r"(?i)(?<![A-Za-z0-9])[A-Za-z]:[\\/]+(?:Users|Documents|Desktop|AppData|OneDrive|Downloads)(?:[\\/]|$)"
    r"|(?<![A-Za-z0-9])/(?:home|Users)/[A-Za-z0-9._-]+/"
)

INLINE_LINK_RE = re.compile(
    r"!?\[[^\]]*\]\(\s*(?:<([^>\n]+)>|([^\s()]+))"
    r"(?:\s+(?:\"[^\"\n]*\"|'[^'\n]*'|\([^)\n]*\)))?\s*\)"
)
REFERENCE_LINK_RE = re.compile(r"(?m)^[ \t]{0,3}\[[^\]]+\]:[ \t]*(?:<([^>\n]+)>|(\S+))")

FORBIDDEN_DEX_CLASSES = re.compile(
    r"^(?:Replay|JieliPeer|ArtReplay|OtaTransferTest|AbOta|AbOtaTest|BesOta|"
    r"BesOtaTest|FirmwareClient|FirmwarePackage|FirmwareTest|JieliTransfer|"
    r"JieliLoader|JieliClassicLoader|JieliRecovery|JieliUfw|SppOtaFrames|"
    r"SppOtaFramesTest|BluetoothOTAManager|OtaTransfer|ProductArt|"
    r"ServiceClient|ServiceTest|UpgradeSession|CodecAudit)(?:\$.*)?$"
)
FORBIDDEN_DEX_RAW_MARKERS = (
    b"Lcom/lightyear/replay/",
    b"Lio/flutter/",
    b"JieliPeer",
    b"ArtReplay",
    b"OtaTransferTest",
)
FORBIDDEN_APK_EXTENSIONS = {
    ".so", ".webp", ".png", ".jpg", ".jpeg", ".gif", ".bmp", ".aar", ".jar",
    ".ufw", ".bin", ".zip", ".apk", ".keystore", ".jks",
}
VENDOR_ENTRY_RE = re.compile(
    r"(?i)(?:jieli|libjl_|jie_li|bestechnic|flutter|(?:^|/)(?:lib|libs|jni|flutter_assets)/)"
)
PERMISSION_TOKEN_RE = re.compile(r"android\.permission\.[A-Z0-9_]+")


class ReleaseError(RuntimeError):
    """A deterministic release verification failure."""


def read_version_name(root: Path) -> str:
    """Read the default VersionName from build.ps1 so release paths stay in sync."""
    build_script = root / "build.ps1"
    try:
        text = build_script.read_text("utf-8-sig")
    except (OSError, UnicodeDecodeError) as exc:
        raise ReleaseError("Unable to read build.ps1 to determine the release version.") from exc
    match = re.search(r"\[string\]\s*\$VersionName\s*=\s*['\"]([^'\"]+)['\"]", text)
    if not match:
        raise ReleaseError("Could not parse the default [string]$VersionName from build.ps1.")
    version = match.group(1).strip()
    if not version or not re.fullmatch(r"[0-9A-Za-z][0-9A-Za-z._+-]*", version):
        raise ReleaseError(f"Invalid VersionName parsed from build.ps1: {version!r}")
    return version


def release_paths(root: Path) -> tuple[str, Path, Path, Path]:
    version = read_version_name(root)
    apk_rel = Path(f"out/openbuds-control-{version}.apk")
    checksum_rel = apk_rel.parent / (apk_rel.name + ".sha256")
    archive_rel = Path(f"out/openbuds-control-{version}-source.zip")
    return version, apk_rel, checksum_rel, archive_rel


def _sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _run_git(root: Path, *args: str) -> subprocess.CompletedProcess[bytes]:
    git = shutil.which("git")
    if not git:
        raise ReleaseError("Git executable not found on PATH; tracked source list unavailable.")
    try:
        return subprocess.run(
            [git, "-C", str(root), *args],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            check=False,
        )
    except OSError as exc:
        raise ReleaseError("Unable to run Git; tracked source list unavailable.") from exc


def _decode_git_path(raw: bytes) -> str:
    try:
        return raw.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise ReleaseError("Tracked path is not valid UTF-8.") from exc


def list_tracked_files(root: Path) -> list[str]:
    """Return exactly the paths reported by git ls-files -z --cached."""
    top = _run_git(root, "rev-parse", "--show-toplevel")
    if top.returncode != 0:
        raise ReleaseError(
            "Project root is not a Git work tree; initialize Git and stage the release files first."
        )
    try:
        top_path = Path(top.stdout.decode("utf-8", "replace").strip()).resolve()
    except OSError as exc:
        raise ReleaseError("Unable to resolve the Git work tree root.") from exc
    if top_path != root.resolve():
        raise ReleaseError("Project root is not the top level of its own Git work tree.")

    listing = _run_git(root, "ls-files", "-z", "--cached")
    if listing.returncode != 0:
        raise ReleaseError("git ls-files failed; cannot determine the tracked source list.")
    names = [_decode_git_path(part) for part in listing.stdout.split(b"\0") if part]
    if not names:
        raise ReleaseError(
            "No tracked files found (git ls-files -z --cached is empty). Stage the release files first."
        )
    if len(names) != len(set(names)):
        raise ReleaseError("git ls-files returned duplicate paths.")

    staged = _run_git(root, "ls-files", "-z", "--cached", "--stage")
    if staged.returncode != 0:
        raise ReleaseError("git ls-files --stage failed; cannot verify tracked entry types.")
    staged_names: set[str] = set()
    for record in staged.stdout.split(b"\0"):
        if not record:
            continue
        meta, sep, raw_name = record.partition(b"\t")
        if not sep:
            raise ReleaseError("Malformed git ls-files --stage output.")
        fields = meta.split(b" ")
        if len(fields) != 3:
            raise ReleaseError("Malformed git ls-files --stage metadata.")
        mode, _, stage = fields
        name = _decode_git_path(raw_name)
        staged_names.add(name)
        if stage != b"0":
            raise ReleaseError(f"Unmerged Git entry is not allowed in a release: {name}")
        if mode not in (b"100644", b"100755"):
            raise ReleaseError(f"Tracked symlink, submodule or special entry is not allowed: {name}")
    if staged_names != set(names):
        raise ReleaseError("Tracked file list changed while it was being read; retry the packaging step.")
    return sorted(names)


def validate_tracked_path(name: str) -> str:
    if not name or "\x00" in name or "\\" in name or name.startswith("/"):
        raise ReleaseError(f"Unsafe tracked path rejected: {name!r}")
    if re.match(r"^[A-Za-z]:", name):
        raise ReleaseError(f"Absolute tracked path rejected: {name}")
    if any(part in ("", ".", "..") for part in name.split("/")):
        raise ReleaseError(f"Path traversal or non-canonical tracked path rejected: {name}")
    pure = PurePosixPath(name)
    if pure.is_absolute():
        raise ReleaseError(f"Absolute tracked path rejected: {name}")
    for segment in name.split("/"):
        if FORBIDDEN_SEGMENT.match(segment):
            raise ReleaseError(f"Forbidden tracked directory or build tree: {name}")
    lower = name.lower()
    if any(lower.endswith(ext) for ext in FORBIDDEN_TEXT_EXTENSIONS):
        raise ReleaseError(f"Forbidden tracked binary, archive, firmware or key file: {name}")
    if lower.rsplit("/", 1)[-1] in FORBIDDEN_BASENAMES:
        raise ReleaseError(f"Forbidden tracked vendor or local configuration file: {name}")
    return name


def tracked_source_files(root: Path) -> list[str]:
    root = root.resolve()
    names = list_tracked_files(root)
    for name in names:
        validate_tracked_path(name)
        current = root
        for index, part in enumerate(name.split("/")):
            current = current / part
            try:
                info = current.lstat()
            except FileNotFoundError as exc:
                raise ReleaseError(f"Tracked file is missing from the worktree: {name}") from exc
            if stat.S_ISLNK(info.st_mode):
                raise ReleaseError(f"Tracked path uses a symlink: {name}")
            if index == len(name.split("/")) - 1 and not stat.S_ISREG(info.st_mode):
                raise ReleaseError(f"Tracked entry is not a regular file: {name}")
        try:
            current.resolve().relative_to(root)
        except ValueError as exc:
            raise ReleaseError(f"Tracked path escapes the project root: {name}") from exc
    missing = REQUIRED_TRACKED - set(names)
    if missing:
        raise ReleaseError("Required tracked file(s) missing: " + ", ".join(sorted(missing)))
    return names


def verify_manifest(root: Path) -> None:
    path = root / "AndroidManifest.xml"
    try:
        raw = path.read_bytes()
        tree = ET.fromstring(raw)
    except (OSError, ET.ParseError) as exc:
        raise ReleaseError("AndroidManifest.xml is missing or not valid XML.") from exc
    if tree.tag != "manifest":
        raise ReleaseError("AndroidManifest.xml root element is not <manifest>.")
    if tree.attrib.get("package") != EXPECTED_PACKAGE:
        raise ReleaseError("AndroidManifest.xml package is not the expected OpenBuds Control package.")

    permission_elements: dict[str, ET.Element] = {}
    for element in tree.iter():
        local = element.tag.rsplit("}", 1)[-1]
        if local == "queries":
            raise ReleaseError("AndroidManifest.xml must not declare <queries>.")
        if local in ("uses-permission", "uses-permission-sdk-23"):
            name = element.attrib.get(ANDROID_NS + "name", "")
            if not name:
                raise ReleaseError("AndroidManifest.xml contains a permission without android:name.")
            if name in NETWORK_PERMISSIONS:
                raise ReleaseError(f"AndroidManifest.xml declares forbidden network permission: {name}")
            if name not in ALLOWED_PERMISSIONS:
                raise ReleaseError(f"AndroidManifest.xml declares an unexpected permission: {name}")
            permission_elements[name] = element
    for name in sorted(LEGACY_MAX_SDK_30 & set(permission_elements)):
        if permission_elements[name].attrib.get(ANDROID_NS + "maxSdkVersion") != "30":
            raise ReleaseError(f"Legacy permission must be capped at API 30: {name}")

    application = next(
        (element for element in tree if element.tag.rsplit("}", 1)[-1] == "application"), None
    )
    if application is None:
        raise ReleaseError("AndroidManifest.xml has no <application> element.")
    if application.attrib.get(ANDROID_NS + "usesCleartextTraffic", "false").lower() == "true":
        raise ReleaseError("AndroidManifest.xml enables cleartext traffic.")
    activities = {
        element.attrib.get(ANDROID_NS + "name", "")
        for element in application
        if element.tag.rsplit("}", 1)[-1] == "activity"
    }
    if ".MainActivity" not in activities and f"{EXPECTED_PACKAGE}.MainActivity" not in activities:
        raise ReleaseError("AndroidManifest.xml does not declare MainActivity.")


def verify_license(root: Path) -> None:
    path = root / "LICENSE"
    try:
        text = path.read_text("utf-8-sig")
    except (OSError, UnicodeDecodeError) as exc:
        raise ReleaseError("LICENSE is missing or unreadable.") from exc
    markers = (
        "MIT License",
        "Copyright (c)",
        "Permission is hereby granted, free of charge",
        'THE SOFTWARE IS PROVIDED "AS IS"',
        "WITHOUT WARRANTY OF ANY KIND",
    )
    if not all(marker in text for marker in markers):
        raise ReleaseError("LICENSE is not the expected MIT license text.")


def verify_readme(root: Path) -> None:
    path = root / "README.md"
    try:
        text = path.read_text("utf-8-sig")
    except (OSError, UnicodeDecodeError) as exc:
        raise ReleaseError("README.md is missing or unreadable.") from exc
    if "OpenBuds Control" not in text or "MIT License" not in text:
        raise ReleaseError("README.md must identify OpenBuds Control and reference the MIT License.")


def _read_text_for_scan(path: Path) -> str | None:
    data = path.read_bytes()
    if path.suffix.lower() in IMAGE_EXTENSIONS or data.startswith(b"\x89PNG\r\n\x1a\n"):
        return None
    if data.startswith((b"\xff\xfe", b"\xfe\xff")):
        try:
            return data.decode("utf-16")
        except UnicodeDecodeError:
            return None
    if b"\x00" in data[:4096]:
        return None
    try:
        return data.decode("utf-8-sig")
    except UnicodeDecodeError:
        return data.decode("utf-8", errors="replace")


def _is_unit_test_fixture(name: str) -> bool:
    # Top-level Java unit tests intentionally use synthetic fixture addresses.
    # Every other tracked text file must be free of MAC-address patterns.
    return name.startswith("tests/") and name.count("/") == 1 and name.endswith(".java")


def scan_private_content(root: Path, files: list[str]) -> None:
    findings: list[str] = []
    for name in files:
        path = root.joinpath(*name.split("/"))
        try:
            text = _read_text_for_scan(path)
        except OSError as exc:
            raise ReleaseError(f"Unable to read tracked file for privacy scan: {name}") from exc
        if text is None:
            continue
        allow_mac = _is_unit_test_fixture(name)
        for line_number, line in enumerate(text.splitlines(), 1):
            if not allow_mac and MAC_RE.search(line):
                findings.append(f"private MAC address pattern in {name}:{line_number}")
            if PRIVATE_IP_RE.search(line):
                findings.append(f"private IP address pattern in {name}:{line_number}")
            if MACHINE_PATH_RE.search(line):
                findings.append(f"machine-specific path pattern in {name}:{line_number}")
    if findings:
        raise ReleaseError("Sensitive content check failed:\n  - " + "\n  - ".join(findings))


def _strip_markdown_code(text: str) -> str:
    text = re.sub(r"(?ms)^[ \t]{0,3}(?:```|~~~)[^\n]*\n.*?^[ \t]{0,3}(?:```|~~~)[ \t]*$", "", text)
    return re.sub(r"`[^`\n]*`", "", text)


def verify_markdown_links(root: Path, files: list[str]) -> None:
    tracked = set(files)
    for name in files:
        if not name.lower().endswith(".md"):
            continue
        path = root.joinpath(*name.split("/"))
        try:
            text = _strip_markdown_code(path.read_text("utf-8-sig"))
        except (OSError, UnicodeDecodeError) as exc:
            raise ReleaseError(f"Markdown file is missing or unreadable: {name}") from exc
        destinations: list[str] = []
        for match in INLINE_LINK_RE.finditer(text):
            destinations.append(match.group(1) or match.group(2))
        for match in REFERENCE_LINK_RE.finditer(text):
            destinations.append(match.group(1) or match.group(2))
        for destination in destinations:
            dest = destination.strip()
            if not dest or dest.startswith("#"):
                continue
            if re.match(r"^[A-Za-z][A-Za-z0-9+.-]*:", dest) or dest.startswith("//"):
                continue
            target_part = dest.split("#", 1)[0].split("?", 1)[0]
            if not target_part:
                continue
            target_part = urllib.parse.unquote(target_part)
            if (
                target_part.startswith("/")
                or "\\" in target_part
                or re.match(r"^[A-Za-z]:", target_part)
            ):
                raise ReleaseError(f"Markdown relative link must stay repo-relative in {name}.")
            target = posixpath.normpath(posixpath.join(posixpath.dirname(name), target_part))
            if target == ".." or target.startswith("../"):
                raise ReleaseError(f"Markdown relative link escapes the repository in {name}.")
            if target not in tracked:
                raise ReleaseError(f"Broken relative Markdown link in {name}: target is not tracked.")


def _extract_apk_strings(data: bytes) -> list[str]:
    strings = [match.group(0).decode("ascii") for match in re.finditer(rb"[\x20-\x7e]{4,}", data)]
    strings.extend(
        match.group(0).decode("utf-16le")
        for match in re.finditer(rb"(?:[\x20-\x7e]\x00){4,}", data)
    )
    return strings


def verify_apk(root: Path, apk_rel: Path, checksum_rel: Path) -> dict[str, object]:
    apk = root / apk_rel
    if not apk.is_file():
        raise ReleaseError(f"APK not found: {apk_rel.as_posix()} (build it before packaging).")
    digest = _sha256_file(apk)
    sidecar = apk.parent / (apk.name + ".sha256")
    if not sidecar.is_file():
        raise ReleaseError(f"Missing APK checksum file: {checksum_rel.as_posix()}")
    try:
        lines = [line.strip() for line in sidecar.read_text("utf-8-sig").splitlines() if line.strip()]
    except (OSError, UnicodeDecodeError) as exc:
        raise ReleaseError("APK checksum file is unreadable.") from exc
    if len(lines) != 1:
        raise ReleaseError("Malformed APK checksum file: expected exactly one checksum line.")
    parts = lines[0].split()
    if len(parts) not in (1, 2) or not re.fullmatch(r"[0-9a-fA-F]{64}", parts[0]):
        raise ReleaseError("Malformed APK checksum file: expected a SHA-256 digest.")
    if len(parts) == 2 and Path(parts[1].lstrip("*")).name != apk.name:
        raise ReleaseError("APK checksum file names a different file.")
    if parts[0].lower() != digest:
        raise ReleaseError(f"APK SHA-256 does not match {checksum_rel.as_posix()}.")

    try:
        with ZipFile(apk) as archive:
            if archive.testzip() is not None:
                raise ReleaseError("APK ZIP integrity check failed.")
            infos = archive.infolist()
            names = [info.filename for info in infos]
            if not names or len(names) != len(set(names)):
                raise ReleaseError("APK has no entries or contains duplicate entry names.")
            for name in names:
                if (
                    name.startswith("/")
                    or "\\" in name
                    or any(part in ("", ".", "..") for part in name.split("/"))
                ):
                    raise ReleaseError(f"Unsafe APK entry name rejected: {name}")
                lower = name.lower()
                if any(lower.endswith(ext) for ext in FORBIDDEN_APK_EXTENSIONS):
                    raise ReleaseError(f"Forbidden binary, image or archive in APK: {name}")
                if VENDOR_ENTRY_RE.search(name):
                    raise ReleaseError(f"Vendor SDK, native library or Flutter entry in APK: {name}")
            required_entries = {"AndroidManifest.xml", "classes.dex", "resources.arsc"}
            missing = required_entries - set(names)
            if missing:
                raise ReleaseError("APK is missing required entries: " + ", ".join(sorted(missing)))

            dex_names = [name for name in names if name.lower().endswith(".dex")]
            code = b"".join(archive.read(name) for name in dex_names)
            descriptors = {
                match.group(0).decode("ascii")
                for match in re.finditer(rb"L[A-Za-z0-9_/$]+;", code)
            }
            missing_classes = [
                cls for cls in REQUIRED_DEX_CLASSES
                if f"L{EXPECTED_PACKAGE.replace('.', '/')}/{cls};" not in descriptors
            ]
            if missing_classes:
                raise ReleaseError("APK DEX is missing production class(es): " + ", ".join(missing_classes))
            for marker in FORBIDDEN_DEX_RAW_MARKERS:
                if marker in code:
                    raise ReleaseError("APK DEX contains a forbidden replay, Flutter or test marker.")
            for descriptor in sorted(descriptors):
                inner = descriptor[1:-1]
                lower = inner.lower()
                if inner.startswith("com/") and not inner.startswith(EXPECTED_PACKAGE.replace(".", "/") + "/"):
                    raise ReleaseError(f"Foreign or vendor SDK class in APK DEX: {descriptor}")
                if any(token in lower for token in ("/jieli/", "/libjl_", "/flutter/", "/bestechnic/", "/bes/", "/zhijie/", "/bluetrum/", "/sifli/", "/actions/")):
                    raise ReleaseError(f"Vendor SDK class in APK DEX: {descriptor}")
                outer = inner.rsplit("/", 1)[-1].split("$", 1)[0]
                if FORBIDDEN_DEX_CLASSES.match(outer) or outer.endswith(("Test", "Tests")):
                    raise ReleaseError(f"Test or removed-feature class in APK DEX: {descriptor}")

            manifest_strings = _extract_apk_strings(archive.read("AndroidManifest.xml"))
            manifest_joined = "\n".join(manifest_strings)
            manifest_permissions: set[str] = set()
            for text in manifest_strings:
                manifest_permissions.update(PERMISSION_TOKEN_RE.findall(text))
            network = manifest_permissions & NETWORK_PERMISSIONS
            if network:
                raise ReleaseError("APK manifest declares forbidden network permission(s): " + ", ".join(sorted(network)))
            unexpected = manifest_permissions - ALLOWED_PERMISSIONS
            if unexpected:
                raise ReleaseError("APK manifest declares unexpected permission(s): " + ", ".join(sorted(unexpected)))
            if not manifest_permissions:
                raise ReleaseError("APK manifest permissions could not be verified.")
            if EXPECTED_PACKAGE not in manifest_joined or "MainActivity" not in manifest_joined:
                raise ReleaseError("APK manifest does not identify the expected package and MainActivity.")
            if re.search(r"(?<![A-Za-z0-9_])queries(?![A-Za-z0-9_])", manifest_joined):
                raise ReleaseError("APK manifest contains a <queries> declaration.")

            entries = len(names)
            for name in names:
                data = archive.read(name)
                strings = _extract_apk_strings(data)
                for text in strings:
                    if MAC_RE.search(text):
                        raise ReleaseError(f"APK entry contains a private MAC address pattern: {name}")
                    if PRIVATE_IP_RE.search(text):
                        raise ReleaseError(f"APK entry contains a private IP address pattern: {name}")
                    if MACHINE_PATH_RE.search(text):
                        raise ReleaseError(f"APK entry contains a machine-specific path pattern: {name}")
                    tokens = set(PERMISSION_TOKEN_RE.findall(text)) & NETWORK_PERMISSIONS
                    if tokens:
                        raise ReleaseError(f"APK entry references a forbidden network permission: {name}")
    except ReleaseError:
        raise
    except Exception as exc:
        raise ReleaseError("APK verification failed: invalid or unreadable ZIP archive.") from exc
    return {"sha256": digest, "size": apk.stat().st_size, "entries": entries, "dex": len(dex_names)}


def verify_source_archive(archive_path: Path, root: Path, files: list[str]) -> None:
    expected = sorted(files)
    try:
        with ZipFile(archive_path) as archive:
            if archive.testzip() is not None:
                raise ReleaseError("Source archive ZIP integrity check failed.")
            names = archive.namelist()
            if names != expected:
                missing = sorted(set(expected) - set(names))
                extra = sorted(set(names) - set(expected))
                detail = []
                if missing:
                    detail.append("missing: " + ", ".join(missing[:5]))
                if extra:
                    detail.append("extra: " + ", ".join(extra[:5]))
                raise ReleaseError("Source archive entries differ from tracked files (" + "; ".join(detail) + ").")
            if len(names) != len(set(names)):
                raise ReleaseError("Source archive contains duplicate entries.")
            for name in names:
                validate_tracked_path(name)
                disk_data = root.joinpath(*name.split("/")).read_bytes()
                archive_data = archive.read(name)
                if archive_data != disk_data:
                    raise ReleaseError(f"Archive bytes differ from source file: {name}")
    except ReleaseError:
        raise
    except Exception as exc:
        raise ReleaseError("Source archive verification failed: invalid or unreadable ZIP file.") from exc


def write_source_archive(root: Path, files: list[str], archive_rel: Path) -> dict[str, object]:
    out_dir = root / "out"
    out_dir.mkdir(parents=True, exist_ok=True)
    output = root / archive_rel
    temp = out_dir / (output.name + ".tmp")
    try:
        with ZipFile(temp, "w", ZIP_DEFLATED) as archive:
            for name in sorted(files):
                archive.write(root.joinpath(*name.split("/")), arcname=name)
        verify_source_archive(temp, root, files)
        os.replace(temp, output)
    finally:
        if temp.exists():
            temp.unlink()
    return {
        "count": len(files),
        "size": output.stat().st_size,
        "sha256": _sha256_file(output),
    }


def package(root: Path = ROOT, check_only: bool = False) -> dict[str, object]:
    if not __debug__ or sys.flags.optimize:
        raise ReleaseError("Refusing to run under Python -O: integrity checks require assertion-enabled mode.")
    root = Path(root).resolve()
    version, apk_rel, checksum_rel, archive_rel = release_paths(root)
    files = tracked_source_files(root)
    verify_manifest(root)
    verify_license(root)
    verify_readme(root)
    scan_private_content(root, files)
    verify_markdown_links(root, files)
    apk = verify_apk(root, apk_rel, checksum_rel)
    production_sources = sum(name.startswith("src/") and name.endswith(".java") for name in files)
    print(f"Release version: {version}")
    print(f"Tracked files: {len(files)} (production Java sources: {production_sources})")
    print(
        f"APK: {apk_rel.as_posix()} entries={apk['entries']} dex={apk['dex']} "
        f"size={apk['size']} bytes sha256={apk['sha256']}"
    )
    print(f"APK checksum: {checksum_rel.as_posix()} verified")
    if check_only:
        print(f"Check-only: all checks passed; {archive_rel.as_posix()} was not written.")
        return {"check_only": True, "files": len(files), "apk_sha256": apk["sha256"]}
    stats = write_source_archive(root, files, archive_rel)
    print(f"Source archive: {archive_rel.as_posix()}")
    print(f"Files: {stats['count']}")
    print(f"Size: {stats['size']} bytes")
    print(f"SHA-256: {stats['sha256']}")
    return {"check_only": False, "files": stats["count"], "size": stats["size"],
            "sha256": stats["sha256"], "apk_sha256": apk["sha256"]}


def parse_args(argv: list[str] | None = None, archive_rel: str | None = None) -> argparse.Namespace:
    if archive_rel is None:
        _, _, _, archive_rel_path = release_paths(ROOT)
        archive_rel = archive_rel_path.as_posix()
    parser = argparse.ArgumentParser(
        description="Verify APK and package tracked OpenBuds Control sources (offline only)."
    )
    parser.add_argument(
        "--check-only",
        action="store_true",
        help=f"Run every verification without writing {archive_rel}.",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    if not __debug__ or sys.flags.optimize:
        print(
            "error: Python -O / optimized mode is not allowed; run with assertions enabled.",
            file=sys.stderr,
        )
        return 2
    try:
        _, _, _, archive_rel = release_paths(ROOT)
        args = parse_args(argv, archive_rel.as_posix())
        package(ROOT, check_only=args.check_only)
    except ReleaseError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
