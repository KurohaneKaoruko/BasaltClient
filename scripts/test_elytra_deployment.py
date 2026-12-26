"""Compile the real loader deployment helpers against API doubles; no game, Gradle or network."""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "mc/basalt/client/system/modules/movement"
STUBS = {
    "net/minecraft/world/entity/EquipmentSlot.java": "package net.minecraft.world.entity; public enum EquipmentSlot { CHEST }",
    "net/minecraft/world/entity/LivingEntity.java": "package net.minecraft.world.entity; public class LivingEntity { public net.minecraft.world.item.ItemStack getItemBySlot(EquipmentSlot slot) { return new net.minecraft.world.item.ItemStack(); } }",
    "net/minecraft/world/item/ItemStack.java": "package net.minecraft.world.item; public class ItemStack { public boolean canElytraFly(net.minecraft.world.entity.LivingEntity entity) { return true; } }",
    "net/minecraft/client/player/LocalPlayer.java": """package net.minecraft.client.player;
        public class LocalPlayer extends net.minecraft.world.entity.LivingEntity {
            public boolean nativeAllowed, flying; public int nativeCalls;
            public Connection connection = new Connection();
            public boolean tryToStartFallFlying() { nativeCalls++; return nativeAllowed; }
            public boolean isFallFlying() { return flying; }
            public static class Connection { public int sent; public void send(Object packet) { sent++; } }
        }""",
    "net/minecraft/network/protocol/game/ServerboundPlayerCommandPacket.java": """package net.minecraft.network.protocol.game;
        public record ServerboundPlayerCommandPacket(net.minecraft.client.player.LocalPlayer player, Action action) {
            public enum Action { START_FALL_FLYING }
        }""",
    "mc/basalt/client/BasaltClient.java": """package mc.basalt.client;
        public class BasaltClient { public static final Log LOG = new Log();
            public static class Log { public int warnings; public void warn(String text, Object value) { warnings++; } }
        }""",
    PACKAGE + "/ElytraFlightPolicy.java": "package mc.basalt.client.system.modules.movement; public class ElytraFlightPolicy { public static boolean usableWings(net.minecraft.world.item.ItemStack stack) { return true; } }",
    "net/fabricmc/fabric/api/entity/event/v1/EntityElytraEvents.java": """package net.fabricmc.fabric.api.entity.event.v1;
        public class EntityElytraEvents {
            public static final EntityElytraEvents ALLOW = new EntityElytraEvents(), CUSTOM = new EntityElytraEvents();
            public EntityElytraEvents invoker() { return this; }
            public boolean allowElytraFlight(net.minecraft.world.entity.LivingEntity entity) { return true; }
            public boolean useCustomElytra(net.minecraft.world.entity.LivingEntity entity, boolean tick) { return false; }
        }""",
}
CAELUS = """package top.theillusivec4.caelus.mixin.util;
    public class ClientMixinHooks {
        public static int mode, customPackets; public static net.minecraft.client.player.LocalPlayer player;
        public static boolean checkFlight() {
            if (mode == 3) throw new IllegalStateException("fixture integration failure");
            if (mode == 2) { player.flying = true; customPackets++; }
            return mode != 1;
        }
    }"""
PROBE = """package mc.basalt.client.system.modules.movement;
    import net.minecraft.client.player.LocalPlayer;
    public class DeploymentProbe {
        static int checks;
        static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
        public static void main(String[] args) {
            LocalPlayer player = new LocalPlayer();
            player.nativeAllowed = true;
            check(ElytraEquipment.deploy(player)); check(player.nativeCalls == 1 && player.connection.sent == 1);
            player.nativeAllowed = false;
            check(!ElytraEquipment.deploy(player)); check(player.nativeCalls == 2 && player.connection.sent == 1);
            EXTRA
            System.out.println("Deployment checks passed: " + checks);
        }
    }"""
EXTRA = """
    top.theillusivec4.caelus.mixin.util.ClientMixinHooks.player = player;
    top.theillusivec4.caelus.mixin.util.ClientMixinHooks.mode = 1;
    player.nativeAllowed = true;
    check(!ElytraEquipment.deploy(player)); check(player.nativeCalls == 2 && player.connection.sent == 1);
    top.theillusivec4.caelus.mixin.util.ClientMixinHooks.mode = 2;
    check(ElytraEquipment.deploy(player)); check(player.nativeCalls == 2 && player.connection.sent == 1);
    check(top.theillusivec4.caelus.mixin.util.ClientMixinHooks.customPackets == 1);
    player.flying = false;
    top.theillusivec4.caelus.mixin.util.ClientMixinHooks.mode = 3;
    check(!ElytraEquipment.deploy(player)); check(player.nativeCalls == 2 && player.connection.sent == 1);
    check(!ElytraEquipment.deploy(player)); check(mc.basalt.client.BasaltClient.LOG.warnings == 1);
"""


class ElytraDeploymentTests(unittest.TestCase):
    def test_real_loader_helpers(self):
        approved = Path(os.environ.get("LOCALAPPDATA", tempfile.gettempdir())) / "Temp/opencode"
        parent = approved if approved.is_dir() else None
        for loader, caelus in [("fabric", False), ("fabric1201", False), ("neoforge", False), ("forge", False), ("forge", True)]:
            with self.subTest(loader=loader, caelus=caelus), tempfile.TemporaryDirectory(prefix="basalt-deployment-", dir=parent) as temp:
                root = Path(temp); sources = dict(STUBS)
                sources[PACKAGE + "/ElytraEquipment.java"] = (ROOT / "core" / loader / "src/main/java" / PACKAGE / "ElytraEquipment.java").read_text(encoding="utf-8")
                sources[PACKAGE + "/DeploymentProbe.java"] = PROBE.replace("EXTRA", EXTRA if caelus else "")
                if caelus:
                    sources["top/theillusivec4/caelus/mixin/util/ClientMixinHooks.java"] = CAELUS
                files = []
                for name, content in sources.items():
                    path = root / name; path.parent.mkdir(parents=True, exist_ok=True); path.write_text(content, encoding="utf-8"); files.append(str(path))
                subprocess.run([shutil.which("javac"), "-encoding", "UTF-8", "--release", "17", "-d", str(root / "classes"), *files], check=True, capture_output=True, text=True)
                result = subprocess.run([shutil.which("java"), "-cp", str(root / "classes"), PACKAGE.replace("/", ".") + ".DeploymentProbe"], check=True, capture_output=True, text=True)
                print(loader, "Caelus" if caelus else "native", result.stdout.strip())


if __name__ == "__main__":
    unittest.main()
