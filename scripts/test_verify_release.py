import json
from pathlib import Path
import tempfile
import unittest
from zipfile import ZipFile

from verify_release import release_version, verify_artifact, verify_properties


class ReleaseValidationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def artifact(self, loader, embedded_version=None, minecraft="1.21.1", fixture=False, manifest_version=None):
        expected_version = "0.6.0+1.20.1" if loader == "forge" else "0.6.0+1.21.1"
        embedded_version = embedded_version or expected_version
        path = self.root / f"basalt-client-{loader}-{expected_version}.jar"
        with ZipFile(path, "w") as jar:
            jar.writestr("mc/basalt/client/BasaltClient.class", b"fixture")
            if fixture:
                jar.writestr("mc/basalt/client/smoke/RuntimeSmokeTest.class", b"fixture")
            if loader == "fabric":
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
        for loader in ("fabric", "neoforge", "forge"):
            with self.subTest(loader=loader):
                self.assertEqual(len(verify_artifact(self.artifact(loader), loader, "0.6.0+1.21.1", "1.21.1")), 64)

    def test_rejects_old_jar_renamed_to_release_version(self):
        for loader in ("fabric", "neoforge", "forge"):
            with self.subTest(loader=loader), self.assertRaisesRegex(ValueError, "version mismatch"):
                old_version = "0.5.0+1.20.1" if loader == "forge" else "0.5.0+1.21.1"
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
        for loader in ("fabric", "neoforge"):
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


if __name__ == "__main__":
    unittest.main()
