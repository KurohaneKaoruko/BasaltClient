import json
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from verify_release import (LOADERS, artifact_name, packaged_minecraft, packaged_version,
                            release_loaders, release_version, source_directory, verify_artifact, verify_properties)


class ReleaseValidationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def artifact(self, loader, embedded_version=None, minecraft="1.21.1", fixture=False, manifest_version=None):
        expected_version = packaged_version(loader, "0.6.0+1.21.1")
        embedded_version = embedded_version or expected_version
        path = self.root / artifact_name(loader, "0.6.0+1.21.1")
        with ZipFile(path, "w") as jar:
            jar.writestr("mc/basalt/client/BasaltClient.class", b"fixture")
            if fixture:
                jar.writestr("mc/basalt/client/smoke/RuntimeSmokeTest.class", b"fixture")
            if loader in ("fabric", "fabric1201"):
                jar.writestr("fabric.mod.json", json.dumps({"id": "basalt-client", "version": embedded_version,
                                                           "depends": {"minecraft": f"~{minecraft}"}}))
            elif loader == "forge":
                jar.writestr("META-INF/mods.toml", f'''[[mods]]
modId = "basaltclient"
version = "{embedded_version}"
[[dependencies.basaltclient]]
modId = "minecraft"
versionRange = "[1.20.1,1.20.2)"
''')
                jar.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\nImplementation-Version: {manifest_version or embedded_version}\r\n")
            else:
                jar.writestr("META-INF/neoforge.mods.toml", f'''[[mods]]
modId = "basaltclient"
version = "{embedded_version}"
[[dependencies.basaltclient]]
modId = "minecraft"
versionRange = "[{minecraft},1.22)"
''')
                jar.writestr("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\r\nImplementation-Version: {manifest_version or embedded_version}\r\n")
        return path

    def test_accepts_matching_loader_metadata(self):
        for loader in LOADERS:
            with self.subTest(loader=loader):
                minecraft = packaged_minecraft(loader, "1.21.1")
                self.assertEqual(len(verify_artifact(self.artifact(loader, minecraft=minecraft), loader, "0.6.0+1.21.1", "1.21.1")), 64)

    def test_rejects_old_jar_renamed_to_release_version(self):
        for loader in LOADERS:
            with self.subTest(loader=loader), self.assertRaisesRegex(ValueError, "version mismatch"):
                old_version = packaged_version(loader, "0.5.0+1.21.1")
                verify_artifact(self.artifact(loader, old_version), loader, "0.6.0+1.21.1", "1.21.1")

    def test_checks_neoforge_manifest_indirection(self):
        path = self.artifact("neoforge", "${file.jarVersion}", manifest_version="0.6.0+1.21.1")
        verify_artifact(path, "neoforge", "0.6.0+1.21.1", "1.21.1")
        path = self.artifact("neoforge", "${file.jarVersion}", manifest_version="0.5.0+1.21.1")
        with self.assertRaisesRegex(ValueError, "manifest version mismatch"):
            verify_artifact(path, "neoforge", "0.6.0+1.21.1", "1.21.1")

    def test_checks_forge_manifest_and_metadata(self):
        path = self.artifact("forge")
        verify_artifact(path, "forge", "0.6.0+1.21.1", "1.21.1")
        path = self.artifact("forge", manifest_version="0.5.0+1.20.1")
        with self.assertRaisesRegex(ValueError, "manifest version mismatch"):
            verify_artifact(path, "forge", "0.6.0+1.21.1", "1.21.1")

    def test_rejects_wrong_minecraft_version(self):
        for loader in ("fabric", "fabric1201", "neoforge"):
            with self.subTest(loader=loader), self.assertRaisesRegex(ValueError, "Minecraft version mismatch"):
                verify_artifact(self.artifact(loader, minecraft="1.21.4"), loader, "0.6.0+1.21.1", "1.21.1")

    def test_rejects_packaged_smoke_fixture(self):
        with self.assertRaisesRegex(ValueError, "Test fixture packaged"):
            verify_artifact(self.artifact("fabric", fixture=True), "fabric", "0.6.0+1.21.1", "1.21.1")

    def test_rejects_unbumped_gradle_version(self):
        (self.root / "gradle.properties").write_text("mod_version=0.5.0+1.21.1\nminecraft_version=1.21.1\n")
        with self.assertRaisesRegex(ValueError, "does not match mod_version"):
            verify_properties(self.root, "v0.6.0+1.21.1")

    def test_accepts_matching_gradle_properties(self):
        (self.root / "gradle.properties").write_text("mod_version=0.6.0+1.21.1\nminecraft_version=1.21.1\n")
        self.assertEqual(verify_properties(self.root, "v0.6.0+1.21.1"), ("0.6.0+1.21.1", "1.21.1"))

    def test_rejects_invalid_tag(self):
        for tag in ("v0.6.0", "v0.6.0+1.21.1/other", "repair-v0.6.0", "v0.6.0+1.21.1\n"):
            with self.subTest(tag=tag), self.assertRaisesRegex(ValueError, "Invalid release tag"):
                release_version(tag)

    def test_keeps_fabric_1201_artifact_name(self):
        self.assertEqual(artifact_name("fabric1201", "0.6.0+1.21.1"),
                         "basalt-client-fabric-1.20.1-0.6.0+1.20.1.jar")

    def test_rejects_unknown_loader(self):
        with self.assertRaisesRegex(ValueError, "Unknown loader"):
            artifact_name("addon", "0.6.0+1.21.1")

    def test_monorepo_checks_all_core_targets_not_addons(self):
        (self.root / "core").mkdir()
        (self.root / "addons/example").mkdir(parents=True)
        self.assertEqual(source_directory(self.root), self.root / "core")
        self.assertEqual(release_loaders(self.root), LOADERS)

    def test_historical_two_loader_checkout_still_supported(self):
        for loader in ("fabric", "neoforge"):
            directory = self.root / loader
            directory.mkdir()
            (directory / "build.gradle").touch()
        self.assertEqual(source_directory(self.root), self.root)
        self.assertEqual(release_loaders(self.root), ("fabric", "neoforge"))

    def test_rejects_directory_without_core_projects(self):
        with self.assertRaisesRegex(ValueError, "No core loader projects"):
            release_loaders(self.root)

    def test_rejects_addon_classes_in_core_jar(self):
        path = self.artifact("fabric")
        with ZipFile(path, "a") as jar:
            jar.writestr("mc/basalt/addons/example/ExampleAddon.class", b"fixture")
        with self.assertRaisesRegex(ValueError, "Addon classes bundled"):
            verify_artifact(path, "fabric", "0.6.0+1.21.1", "1.21.1")


if __name__ == "__main__":
    unittest.main()
