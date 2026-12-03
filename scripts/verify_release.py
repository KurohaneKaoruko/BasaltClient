"""Check release tags, build properties, and both loaders' packaged versions."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import tomllib
from zipfile import ZipFile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def release_version(tag):
    match = re.fullmatch(r"v(\d+\.\d+\.\d+\+(\d+\.\d+(?:\.\d+)?))", tag)
    require(match is not None, f"Invalid release tag: {tag}")
    return match.group(1), match.group(2)


def verify_properties(root, tag):
    version, minecraft = release_version(tag)
    properties = {}
    for line in (root / "gradle.properties").read_text(encoding="utf-8-sig").splitlines():
        key, separator, value = line.partition("=")
        if separator and not key.lstrip().startswith(("#", "!")):
            properties[key.strip()] = value.strip()
    require(properties.get("mod_version") == version,
            f"Tag {tag} does not match mod_version={properties.get('mod_version')}")
    require(properties.get("minecraft_version") == minecraft,
            f"Tag {tag} does not match minecraft_version={properties.get('minecraft_version')}")
    return version, minecraft


def packaged_version(loader, version):
    if loader == "forge":
        return f"{version.split('+', 1)[0]}+1.20.1"
    return version


def packaged_minecraft(loader, minecraft):
    return "1.20.1" if loader == "forge" else minecraft


def verify_artifact(path, loader, version, minecraft):
    require(loader in ("fabric", "neoforge", "forge"), f"Unknown loader: {loader}")
    artifact_version = packaged_version(loader, version)
    artifact_minecraft = packaged_minecraft(loader, minecraft)
    require(path.name == f"basalt-client-{loader}-{artifact_version}.jar",
            f"Unexpected artifact name: {path.name}")
    with ZipFile(path) as jar:
        require(jar.testzip() is None, f"Corrupted jar: {path}")
        require("mc/basalt/client/BasaltClient.class" in jar.namelist(), f"Missing client classes: {path}")
        unwanted = [name for name in jar.namelist()
                    if name.startswith(("mc/basalt/client/smoke/", "mc/basalt/client/system/config/RegressionTests",
                                        "mc/basalt/client/system/config/NeoForgeRegressionTests"))]
        require(not unwanted, f"Test fixture packaged in {path}: {unwanted}")
        if loader == "fabric":
            metadata = json.loads(jar.read("fabric.mod.json"))
            require(metadata["id"] == "basalt-client", f"Unexpected Fabric mod id: {path}")
            require(metadata["version"] == artifact_version, f"Fabric metadata version mismatch: {path}")
            require(metadata["depends"]["minecraft"] == f"~{artifact_minecraft}",
                    f"Fabric Minecraft version mismatch: {path}")
        elif loader == "neoforge":
            metadata = tomllib.loads(jar.read("META-INF/neoforge.mods.toml").decode("utf-8"))
            mod = next((item for item in metadata["mods"] if item["modId"] == "basaltclient"), None)
            require(mod is not None, f"Missing NeoForge mod declaration: {path}")
            manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8").replace("\r\n", "\n").replace("\n ", "")
            fields = dict(line.split(": ", 1) for line in manifest.splitlines() if ": " in line)
            require(fields.get("Implementation-Version") == artifact_version,
                    f"NeoForge manifest version mismatch: {path}")
            require(mod["version"] in (artifact_version, "${file.jarVersion}"),
                    f"NeoForge metadata version mismatch: {path}")
            dependency = next(item for item in metadata["dependencies"]["basaltclient"] if item["modId"] == "minecraft")
            require(dependency["versionRange"].startswith(f"[{artifact_minecraft},"),
                    f"NeoForge Minecraft version mismatch: {path}")
        else:
            metadata = tomllib.loads(jar.read("META-INF/mods.toml").decode("utf-8"))
            mod = next((item for item in metadata["mods"] if item["modId"] == "basaltclient"), None)
            require(mod is not None, f"Missing Forge mod declaration: {path}")
            require(mod["version"] == artifact_version, f"Forge metadata version mismatch: {path}")
            manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8").replace("\r\n", "\n").replace("\n ", "")
            fields = dict(line.split(": ", 1) for line in manifest.splitlines() if ": " in line)
            require(fields.get("Implementation-Version") == artifact_version,
                    f"Forge manifest version mismatch: {path}")
            dependency = next(item for item in metadata["dependencies"]["basaltclient"] if item["modId"] == "minecraft")
            require(dependency["versionRange"].startswith(f"[{artifact_minecraft},"),
                    f"Forge Minecraft version mismatch: {path}")
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--properties-only", action="store_true")
    parser.add_argument("--artifacts-dir", type=Path, help="Directory containing downloaded release jars")
    args = parser.parse_args()
    version, minecraft = verify_properties(args.root, args.tag)
    print(f"Verified {args.tag}: mod_version={version}, minecraft_version={minecraft}")
    if args.properties_only:
        return
    for loader in ("fabric", "neoforge", "forge"):
        directory = args.artifacts_dir if args.artifacts_dir is not None else args.root / loader / "build/libs"
        path = directory / f"basalt-client-{loader}-{packaged_version(loader, version)}.jar"
        digest = verify_artifact(path, loader, version, minecraft)
        print(f"Verified {path}: sha256:{digest}")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError, StopIteration) as error:
        sys.exit(f"Release validation failed: {error}")
