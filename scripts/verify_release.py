"""Check core release tags and packaged versions without including addon artifacts."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import tomllib
from zipfile import BadZipFile, ZipFile


LOADERS = ("fabric", "fabric1201", "neoforge", "forge")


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
    if loader in ("forge", "fabric1201"):
        return f"{version.split('+', 1)[0]}+1.20.1"
    return version


def packaged_minecraft(loader, minecraft):
    return "1.20.1" if loader in ("forge", "fabric1201") else minecraft


def artifact_name(loader, version):
    require(loader in LOADERS, f"Unknown loader: {loader}")
    name = "fabric-1.20.1" if loader == "fabric1201" else loader
    return f"basalt-client-{name}-{packaged_version(loader, version)}.jar"


def source_directory(root):
    # Historical release repair jobs still check out the pre-monorepo layout.
    return root / "core" if (root / "core").is_dir() else root


def release_loaders(root):
    source = source_directory(root)
    if source != root:
        return LOADERS
    loaders = tuple(loader for loader in LOADERS if (source / loader / "build.gradle").is_file())
    require(loaders, f"No core loader projects found in {source}")
    return loaders


def verify_artifact(path, loader, version, minecraft):
    artifact_version = packaged_version(loader, version)
    artifact_minecraft = packaged_minecraft(loader, minecraft)
    require(path.name == artifact_name(loader, version),
            f"Unexpected artifact name: {path.name}")
    with ZipFile(path) as jar:
        require(jar.testzip() is None, f"Corrupted jar: {path}")
        require("mc/basalt/client/BasaltClient.class" in jar.namelist(), f"Missing client classes: {path}")
        require(not any(name.startswith("mc/basalt/addons/") for name in jar.namelist()),
                f"Addon classes bundled in core artifact: {path}")
        unwanted = [name for name in jar.namelist()
                    if name.startswith(("mc/basalt/client/smoke/", "mc/basalt/client/system/config/RegressionTests",
                                        "mc/basalt/client/system/config/NeoForgeRegressionTests"))]
        require(not unwanted, f"Test fixture packaged in {path}: {unwanted}")
        if loader in ("fabric", "fabric1201"):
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
    for loader in release_loaders(args.root):
        directory = args.artifacts_dir if args.artifacts_dir is not None else source_directory(args.root) / loader / "build/libs"
        path = directory / artifact_name(loader, version)
        digest = verify_artifact(path, loader, version, minecraft)
        print(f"Verified {path}: sha256:{digest}")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, KeyError, OSError, StopIteration, BadZipFile) as error:
        sys.exit(f"Release validation failed: {error}")
