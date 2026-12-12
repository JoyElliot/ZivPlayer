#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""校验当前 Exo APK；也可显式核验历史 libmpv 产物。"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import sys
import tomllib
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "native/tools"))
import android_staging_tool as staging

require = staging.require


class Dex:
    """Only the standard DEX tables needed to check native method registration."""

    def __init__(self, raw: bytes):
        self.raw = raw
        require(raw[:4] == b"dex\n" and raw[7] == 0 and raw[4:7] in (b"035", b"037", b"038", b"039", b"040"),
                "unsupported DEX version")
        require(self.u32(32) == len(raw) and self.u32(40) == 0x12345678, "DEX header differs")
        self.string_count, self.string_offset = self.u32(56), self.u32(60)
        self.type_count, self.type_offset = self.u32(64), self.u32(68)
        self.proto_count, self.proto_offset = self.u32(72), self.u32(76)
        self.field_count, self.field_offset = self.u32(80), self.u32(84)
        self.method_count, self.method_offset = self.u32(88), self.u32(92)
        self.class_count, self.class_offset = self.u32(96), self.u32(100)

    def u32(self, offset: int) -> int:
        return struct.unpack_from("<I", self.raw, offset)[0]

    def uleb(self, offset: int) -> tuple[int, int]:
        value = 0
        for index in range(5):
            byte = self.raw[offset]
            offset += 1
            value |= (byte & 0x7f) << (index * 7)
            if byte < 0x80:
                return value, offset
        raise ValueError("oversized DEX uleb128")

    def string(self, index: int) -> str:
        require(0 <= index < self.string_count, "invalid DEX string index")
        _, offset = self.uleb(self.u32(self.string_offset + index * 4))
        end = self.raw.index(b"\0", offset)
        # JNI names and descriptors are ASCII; unrelated MUTF-8 literals aren't inspected.
        return self.raw[offset:end].decode("utf-8", errors="replace")

    def type(self, index: int) -> str:
        require(0 <= index < self.type_count, "invalid DEX type index")
        return self.string(self.u32(self.type_offset + index * 4))

    def descriptor(self, index: int) -> str:
        require(0 <= index < self.proto_count, "invalid DEX proto index")
        offset = self.proto_offset + index * 12
        returns, parameters = self.type(self.u32(offset + 4)), self.u32(offset + 8)
        arguments = ""
        if parameters:
            count = self.u32(parameters)
            require(count < 65536, "oversized DEX parameter list")
            arguments = "".join(self.type(struct.unpack_from("<H", self.raw, parameters + 4 + i * 2)[0])
                                for i in range(count))
        return f"({arguments}){returns}"

    def native_methods(self, class_data: int, class_type: int) -> dict[str, str]:
        if class_data == 0:
            return {}
        cursor, sizes = class_data, []
        for _ in range(4):
            size, cursor = self.uleb(cursor)
            sizes.append(size)
        for _ in range(sizes[0] + sizes[1]):
            _, cursor = self.uleb(cursor)
            _, cursor = self.uleb(cursor)
        natives = {}
        for count in sizes[2:]:
            method_index = 0
            for _ in range(count):
                delta, cursor = self.uleb(cursor)
                flags, cursor = self.uleb(cursor)
                code_offset, cursor = self.uleb(cursor)
                method_index += delta
                require(method_index < self.method_count, "invalid DEX method index")
                if flags & 0x100:
                    offset = self.method_offset + method_index * 8
                    require(struct.unpack_from("<H", self.raw, offset)[0] == class_type,
                            "native DEX method has a different declaring class")
                    require(code_offset == 0, "native DEX method has a code item")
                    proto = struct.unpack_from("<H", self.raw, offset + 2)[0]
                    name = self.string(self.u32(offset + 4))
                    require(name not in natives, "overloaded/repeated JNI method name")
                    natives[name] = self.descriptor(proto)
        return natives

    def class_fields(self, class_data: int, class_type: int) -> dict[str, str]:
        if class_data == 0:
            return {}
        cursor, sizes = class_data, []
        for _ in range(4):
            size, cursor = self.uleb(cursor)
            sizes.append(size)
        fields = {}
        for count in sizes[:2]:
            field_index = 0
            for _ in range(count):
                delta, cursor = self.uleb(cursor)
                _, cursor = self.uleb(cursor)
                field_index += delta
                require(field_index < self.field_count, "invalid DEX field index")
                offset = self.field_offset + field_index * 8
                declaring_class, field_type, name_idx = struct.unpack_from("<HHI", self.raw, offset)
                require(declaring_class == class_type, "DEX field has a different declaring class")
                fields[self.string(name_idx)] = self.type(field_type)
        return fields

    def find_classes_with_fields(self, required_names: set[str]) -> list[tuple[str, dict[str, str]]]:
        matches = []
        for index in range(self.class_count):
            offset = self.class_offset + index * 32
            class_type = self.u32(offset)
            fields = self.class_fields(self.u32(offset + 24), class_type)
            if required_names <= fields.keys():
                matches.append((self.type(class_type), fields))
        return matches

    def find_binding(self, descriptor: str) -> list[dict[str, str]]:
        found = []
        for index in range(self.class_count):
            offset = self.class_offset + index * 32
            name = self.type(self.u32(offset))
            require(not name.startswith("Ldev/jdtech/mpv/") and not name.endswith("/BootstrapMpvClient;"),
                    f"bootstrap class still packaged: {name}")
            if name == descriptor:
                found.append(self.native_methods(self.u32(offset + 24), self.u32(offset)))
        return found


def platform_libraries(abis: set[str]) -> dict[str, dict]:
    """Every AndroidX native helper is bound to its exact locked and verified AAR."""
    helpers = (
        ("androidx.graphics", "graphics-path", "1.0.1", "graphics-path-1.0.1.aar", "libandroidx.graphics.path.so"),
        ("androidx.datastore", "datastore-core-android", "1.3.0", "datastore-core.aar", "libdatastore_shared_counter.so"),
    )
    dependency_lock = (ROOT / "apps/android/gradle.lockfile").read_text(encoding="utf-8")
    metadata = ET.parse(ROOT / "gradle/verification-metadata.xml").getroot()
    for node in metadata.iter():
        node.tag = node.tag.rsplit("}", 1)[-1]
    cache = Path(os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle")))
    result = {}
    for group, artifact, version, aar_name, library in helpers:
        coordinate = f"{group}:{artifact}:{version}"
        require(any(line.startswith(coordinate + "=") for line in dependency_lock.splitlines()),
                f"AndroidX helper is not in the application dependency lock: {coordinate}")
        checksums = [node.attrib["value"] for component in metadata.iter("component")
                     if component.attrib == {"group": group, "name": artifact, "version": version}
                     for entry in component.findall("artifact") if entry.get("name") == aar_name
                     for node in entry.findall("sha256")]
        require(len(checksums) == 1, f"AndroidX helper needs one accepted AAR checksum: {coordinate}")
        candidates = list((cache / "caches/modules-2/files-2.1" / group / artifact / version).glob(f"*/{aar_name}"))
        accepted = [path for path in candidates if staging.digest(path)[0] == checksums[0]]
        require(bool(accepted), f"Verified AndroidX helper AAR is missing: {coordinate}")
        with zipfile.ZipFile(accepted[0]) as archive:
            for abi in abis:
                name = f"lib/{abi}/{library}"
                raw = archive.read(f"jni/{abi}/{library}")
                require(raw[:6] == b"\x7fELF\x02\x01", f"AndroidX helper is not little-endian ELF64: {name}")
                require(struct.unpack_from("<H", raw, 18)[0] == {"arm64-v8a": 183, "x86_64": 62}[abi],
                        f"AndroidX helper machine differs: {name}")
                phoff = struct.unpack_from("<Q", raw, 32)[0]
                entry_size, count = struct.unpack_from("<HH", raw, 54)
                require(entry_size == 56 and 0 < count < 256, f"Invalid helper program headers: {name}")
                loads = [phoff + index * entry_size for index in range(count)
                         if struct.unpack_from("<I", raw, phoff + index * entry_size)[0] == 1]
                require(bool(loads) and all(struct.unpack_from("<Q", raw, offset + 48)[0] >= 16384 for offset in loads),
                        f"AndroidX helper ELF LOAD alignment is below 16 KiB: {name}")
                result[name] = {"sha256": hashlib.sha256(raw).hexdigest(), "sizeBytes": len(raw),
                                "source": coordinate, "aarSha256": checksums[0]}
    return result


def libass_libraries(abis: set[str]) -> tuple[dict, dict]:
    """Add independent Maven provenance without changing the native execution receipt."""
    lock = json.loads((ROOT / "tools/libass-lock.json").read_text(encoding="utf-8"))
    require(lock["schemaVersion"] == 1 and lock["group"] == "io.github.peerless2012" and lock["version"] == "0.5.1",
            "unsupported libass lock")
    require(set(lock["libraries"]) == {f"{abi}/{lib}" for abi in abis for lib in ("libass.so", "libasskt.so")},
            "libass ABI/library inventory differs")
    require(len(lock["bindings"]) == 3 and sum(map(len, lock["bindings"].values())) == 19,
            "libass requires three JNI classes and nineteen native methods")
    dependency_lock = (ROOT / "apps/android/gradle.lockfile").read_text(encoding="utf-8")
    metadata = ET.parse(ROOT / "gradle/verification-metadata.xml").getroot()
    for node in metadata.iter():
        node.tag = node.tag.rsplit("}", 1)[-1]
    cache = Path(os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle"))) / "caches/modules-2/files-2.1"
    bridge = None
    for artifact, expected_sha in lock["aars"].items():
        coordinate = f"{lock['group']}:{artifact}:{lock['version']}"
        require(any(line.startswith(coordinate + "=") for line in dependency_lock.splitlines()),
                f"libass dependency is not locked: {coordinate}")
        aar_name = f"{artifact}-{lock['version']}.aar"
        checksums = [node.attrib["value"] for component in metadata.iter("component")
                     if component.attrib == {"group": lock["group"], "name": artifact, "version": lock["version"]}
                     for entry in component.findall("artifact") if entry.get("name") == aar_name
                     for node in entry.findall("sha256")]
        require(checksums == [expected_sha], f"libass AAR checksum differs: {coordinate}")
        accepted = [path for path in (cache / lock["group"] / artifact / lock["version"]).glob(f"*/{aar_name}")
                    if staging.digest(path)[0] == expected_sha]
        require(bool(accepted), f"verified libass AAR missing: {coordinate}")
        if artifact == "ass-kt":
            bridge = accepted[0]
    require(bridge is not None, "libass bridge AAR missing")
    result = {}
    with zipfile.ZipFile(bridge) as archive:
        for relative, expected in lock["libraries"].items():
            abi, library = relative.split("/")
            raw = archive.read("jni/" + relative)
            require((hashlib.sha256(raw).hexdigest(), len(raw)) == (expected["sha256"], expected["sizeBytes"]),
                    f"locked libass AAR native bytes differ: {relative}")
            require(raw[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", raw, 16)[0] == 3 and
                    struct.unpack_from("<H", raw, 18)[0] == {"arm64-v8a": 183, "x86_64": 62}[abi],
                    f"libass ELF type or machine differs: {relative}")
            phoff = struct.unpack_from("<Q", raw, 32)[0]
            entry_size, count = struct.unpack_from("<HH", raw, 54)
            require(entry_size == 56 and 0 < count < 256, "invalid libass program headers")
            headers = [struct.unpack_from("<IIQQQQQQ", raw, phoff + i * entry_size) for i in range(count)]
            loads = [header for header in headers if header[0] == 1]
            require(bool(loads) and all(h[7] >= 16384 and h[2] % h[7] == h[3] % h[7] for h in loads),
                    f"libass ELF LOAD alignment differs: {relative}")
            dynamic = [h for h in headers if h[0] == 2]
            require(len(dynamic) == 1, "libass needs exactly one dynamic table")
            tags = []
            for offset in range(dynamic[0][2], dynamic[0][2] + dynamic[0][5], 16):
                tag, value = struct.unpack_from("<qQ", raw, offset)
                if tag == 0:
                    break
                tags.append((tag, value))
            strings = [value for tag, value in tags if tag == 5]
            require(len(strings) == 1, "libass dynamic string table differs")
            string_loads = [h for h in loads if h[3] <= strings[0] < h[3] + h[5]]
            require(len(string_loads) == 1, "libass dynamic strings are not file-backed")
            string_base = string_loads[0][2] + strings[0] - string_loads[0][3]
            def string(value: int) -> str:
                start = string_base + value
                return raw[start:raw.index(b"\0", start)].decode("ascii")
            needed = [string(value) for tag, value in tags if tag == 1]
            sonames = [string(value) for tag, value in tags if tag == 14]
            require(sonames == [library] and needed == lock["needed"][library],
                    f"libass SONAME/NEEDED differs: {relative}")
            require("libc++_shared.so" not in needed, "libass may not require a second C++ runtime")
            result["lib/" + relative] = dict(expected, source="io.github.peerless2012:ass-kt:0.5.1",
                                            aarSha256=lock["aars"]["ass-kt"], needed=needed)
    return result, lock["bindings"]


def manifest_has_manage_external_storage(manifest_bytes: bytes) -> bool:
    permission = "android.permission.MANAGE_EXTERNAL_STORAGE"
    return permission.encode("utf-8") in manifest_bytes or permission.encode("utf-16le") in manifest_bytes


def verify_aab_store_manifest(aab: Path) -> dict:
    """Confirm a Play Store Android App Bundle omits MANAGE_EXTERNAL_STORAGE."""
    with zipfile.ZipFile(aab) as archive:
        manifest_bytes = archive.read("base/manifest/AndroidManifest.xml")
    has_manage_storage = manifest_has_manage_external_storage(manifest_bytes)
    require(not has_manage_storage, "Store AAB must not declare MANAGE_EXTERNAL_STORAGE")
    aab_sha, aab_size = staging.digest(aab)
    return {
        "schemaVersion": 2,
        "flavor": "store",
        "artifact": aab.name,
        "aabSha256": aab_sha,
        "aabSizeBytes": aab_size,
        "hasAllFilesAccessPermission": False,
    }


def verify(apk: Path, engine: str = "exo", flavor: str = "auto") -> dict:
    contract = None
    lock = None
    expected_methods = None
    engine_marker = None
    required_classes = set()
    ass_methods = {}
    if engine == "libmpv":
        lock = staging.read_json(staging.DEFAULT_LOCK)[0]
        staging.verify(staging.DEFAULT_STAGE, lock)
        receipt = staging.read_json(staging.DEFAULT_STAGE / staging.RECEIPT_NAME)[0]
        expected = {f"lib/{item['abi']}/{item['library']}": item for item in receipt["artifacts"]}
        abis = {item["abi"] for item in receipt["artifacts"]}
        contract = tomllib.loads((ROOT / "native/wrapper/jni-contract.toml").read_text(encoding="utf-8"))
        expected_methods = {item["name"]: item["descriptor"] for item in contract["methods"]}
        require(contract["schemaVersion"] == 1 and contract["kind"] == "zivplayer-libmpv-jni-contract" and
                contract["methodCount"] == 16 and
                len(contract["methods"]) == len(expected_methods) == 16,
                "JNI contract schema, cardinality or method uniqueness differs")
    else:
        require(engine == "exo", "unknown playback engine")
        abis = {"arm64-v8a", "x86_64"}
        expected = {}
        dependency_lock = (ROOT / "apps/android/gradle.lockfile").read_text(encoding="utf-8")
        version = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]["media3"]
        expected_configs = {
            "fullDebugRuntimeClasspath",
            "fullPreviewRuntimeClasspath",
            "fullReleaseRuntimeClasspath",
            "storeDebugRuntimeClasspath",
            "storePreviewRuntimeClasspath",
            "storeReleaseRuntimeClasspath",
        }
        require(any(line.startswith(f"androidx.media3:media3-exoplayer:{version}=") and
                    expected_configs <= set(line.split("=", 1)[1].split(","))
                    for line in dependency_lock.splitlines()), "ExoPlayer runtime lock differs from the version catalog")
        engine_marker = f"Media3 ExoPlayer {version}"
        # Manifest entry points keep their names in the optimized APK; Exo internals may be obfuscated.
        required_classes = {"Lio/github/joyelliot/zivplayer/ZivPlayerApplication;",
                            "Lio/github/joyelliot/zivplayer/platform/playback/PlaybackService;"}
    platform = platform_libraries(abis)
    if engine == "exo":
        ass_libraries, ass_methods = libass_libraries(abis)
        platform.update(ass_libraries)
    expected.update(platform)
    ass_bindings = {name: [] for name in ass_methods}
    native_records, bindings = [], []
    found_classes, found_engine_marker = set(), False
    matroska_reflection_fields = {"extractorOutput", "subtitleSample"}
    matroska_field_matches: list[tuple[str, dict[str, str]]] = []
    resolved_flavor = flavor
    if resolved_flavor == "auto":
        lower_name = apk.name.lower()
        if "store" in lower_name:
            resolved_flavor = "store"
        elif "full" in lower_name:
            resolved_flavor = "full"
    with zipfile.ZipFile(apk) as archive, apk.open("rb") as raw_apk:
        names = archive.namelist()
        require(len(names) == len(set(names)), "APK has duplicate ZIP entry names")
        require("AndroidManifest.xml" in names, "APK is missing AndroidManifest.xml")
        has_manage_storage = manifest_has_manage_external_storage(archive.read("AndroidManifest.xml"))
        if resolved_flavor == "store":
            require(not has_manage_storage, "Store APK must not declare MANAGE_EXTERNAL_STORAGE")
        elif resolved_flavor == "full":
            require(has_manage_storage, "Full APK is missing MANAGE_EXTERNAL_STORAGE")
        require({name for name in names if name.endswith(".so")} == set(expected),
                "APK native inventory differs from the selected engine and locked AndroidX helpers")
        for name, item in expected.items():
            info = archive.getinfo(name)
            require(info.compress_type == zipfile.ZIP_STORED, f"native library is compressed: {name}")
            raw_apk.seek(info.header_offset)
            header = raw_apk.read(30)
            require(header[:4] == b"PK\x03\x04", f"invalid ZIP local header: {name}")
            name_bytes, extra_bytes = struct.unpack_from("<HH", header, 26)
            data_offset = info.header_offset + 30 + name_bytes + extra_bytes
            require(data_offset % 16384 == 0, f"native ZIP data isn't 16-KiB aligned: {name}")
            sha = hashlib.sha256()
            with archive.open(info) as stream:
                for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                    sha.update(chunk)
            require((sha.hexdigest(), info.file_size) == (item["sha256"], item["sizeBytes"]),
                    f"packaged native bytes differ from execution audit: {name}")
            native_records.append({"path": name, "sha256": sha.hexdigest(),
                                   "sizeBytes": info.file_size, "dataOffset": data_offset,
                                   "source": platform[name]["source"] if name in platform else "native-execution-receipt"})
        for name in names:
            if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name):
                dex = Dex(archive.read(name))
                for descriptor in ass_methods:
                    ass_bindings[descriptor].extend(dex.find_binding(descriptor))
                if contract is not None:
                    bindings.extend(dex.find_binding(f"L{contract['bindingsClass']};"))
                else:
                    found_engine_marker = found_engine_marker or any(dex.string(i) == engine_marker for i in range(dex.string_count))
                    matroska_field_matches.extend(dex.find_classes_with_fields(matroska_reflection_fields))
                    for index in range(dex.class_count):
                        descriptor = dex.type(dex.u32(dex.class_offset + index * 32))
                        if descriptor in required_classes:
                            found_classes.add(descriptor)
                        require(not descriptor.startswith(("Lio/github/joyelliot/zivplayer/platform/libmpv/", "Ldev/jdtech/mpv/")),
                                "A retired mpv class is still packaged")
    if contract is not None:
        require(bindings == [expected_methods], "APK DEX JNI class or sixteen native method descriptors differ")
    else:
        require(found_classes == required_classes, "APK is missing ZivPlayer application/service entry points")
        require(found_engine_marker, "APK is missing the expected ExoPlayer engine version marker")
        require(all(ass_bindings[name] == [methods] for name, methods in ass_methods.items()),
                "APK libass JNI classes or nineteen native method descriptors differ")
        require(bool(matroska_field_matches),
                "APK is missing MatroskaExtractor reflected fields required by AssMatroskaExtractor (extractorOutput, subtitleSample)")
        unobfuscated_mkv = [fields for descriptor, fields in matroska_field_matches
                            if descriptor == "Landroidx/media3/extractor/mkv/MatroskaExtractor;"]
        if unobfuscated_mkv:
            require(unobfuscated_mkv[0].get("extractorOutput") == "Landroidx/media3/extractor/ExtractorOutput;" and
                    unobfuscated_mkv[0].get("subtitleSample") == "Landroidx/media3/common/util/ParsableByteArray;",
                    "MatroskaExtractor reflected field types changed in Media3")
    apk_sha, apk_size = staging.digest(apk)
    report = {"schemaVersion": 2, "engine": engine, "flavor": resolved_flavor, "apk": apk.name,
              "apkSha256": apk_sha, "apkSizeBytes": apk_size,
              "hasAllFilesAccessPermission": has_manage_storage, "artifacts": native_records,
              "devicePlaybackEvidence": "not-verified", "releaseInput": False}
    if engine_marker is not None:
        report.update(
            engineVersion=engine_marker,
            applicationClasses=sorted(found_classes),
            libassNativeMethods=ass_methods,
            matroskaReflectedFields=sorted(matroska_reflection_fields),
        )
    if contract is not None:
        report.update(nativeReceiptSha256=lock["receiptSha256"], bindingsClass=contract["bindingsClass"],
                      dexNativeMethods=expected_methods, runtimeRegistrationEvidence="pending-device-art-smoke")
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--report", type=Path)
    parser.add_argument("--engine", choices=("exo", "libmpv"), default="exo")
    parser.add_argument("--flavor", choices=("auto", "full", "store"), default="auto")
    args = parser.parse_args()
    try:
        if args.apk.suffix.lower() == ".aab":
            report = verify_aab_store_manifest(args.apk)
            if args.report:
                args.report.parent.mkdir(parents=True, exist_ok=True)
                args.report.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
            print(f"verified store AAB: {report['artifact']}; MANAGE_EXTERNAL_STORAGE absent")
            print(f"SHA-256: {report['aabSha256']}")
            return 0
        report = verify(args.apk, args.engine, args.flavor)
        if args.report:
            args.report.parent.mkdir(parents=True, exist_ok=True)
            args.report.write_text(json.dumps(report, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(
            f"verified APK: {report['apk']}; engine={args.engine}; flavor={report['flavor']}; "
            f"allFilesAccess={report['hasAllFilesAccessPermission']}; "
            f"{len(report['artifacts'])} verified native libraries; 16-KiB ZIP alignment"
        )
        print(f"SHA-256: {report['apkSha256']}")
        return 0
    except (OSError, ValueError, KeyError, IndexError, struct.error, zipfile.BadZipFile) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
