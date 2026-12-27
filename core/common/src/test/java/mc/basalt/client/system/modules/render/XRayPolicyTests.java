package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.BooleanSetting;
import mc.basalt.client.system.settings.ModeSetting;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.HashSet;
import java.util.Set;

public final class XRayPolicyTests {
    public static void main(String[] args) {
        int checks = 0;
        for (int radius = 4; radius <= 32; radius++) {
            Set<Integer> offsets = new HashSet<>();
            for (int i = 0; i <= radius * 2; i++) offsets.add(XRayScanPolicy.centeredOffset(i));
            if (offsets.size() != radius * 2 + 1 || !offsets.contains(-radius) || !offsets.contains(radius))
                throw new AssertionError("Center-first scan must reach every cell exactly once");
            checks++;
        }
        if (!XRayScanPolicy.cullsTerrain("自动兼容") || !XRayScanPolicy.cullsTerrain("原版剔除")
                || XRayScanPolicy.cullsTerrain("兼容方框") || XRayScanPolicy.cullsTerrain("兼容填充"))
            throw new AssertionError("Only explicit markers should keep the terrain");
        checks++;
        boolean batch = Module.batchApplying, xray = BasaltClient.XRAY_ENABLED;
        Module.batchApplying = true;
        Fullbright light = new Fullbright();
        XRay module = new XRay();
        ModeSetting mode = (ModeSetting) light.getSettings().get(0);
        int original = 0x80201008;
        try {
            var stone = Blocks.STONE.defaultBlockState();
            var ore = Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState().setValue(BlockStateProperties.LIT, true);
            var wet = Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true);
            var bedrock = Blocks.BEDROCK.defaultBlockState();
            var lava = Blocks.LAVA.defaultBlockState();
            var settings = module.getSettings();
            ModeSetting path = (ModeSetting) settings.get(0);
            if (XRay.renderState(stone) != stone) throw new AssertionError("Disabled filter must be transparent");
            module.enable();
            if (!BasaltClient.XRAY_ENABLED || !XRay.renderState(stone).isAir() || XRay.renderState(ore) != ore)
                throw new AssertionError("Keep the actual ore state while hiding terrain");
            if (!XRay.renderState(wet).isAir() || !XRay.renderState(bedrock).isAir() || XRay.renderState(lava) != lava)
                throw new AssertionError("Only lava retained by default");
            if (settings.get(4).isVisible() || !settings.get(1).isVisible()) throw new AssertionError("Auto settings visibility");
            ((BooleanSetting) settings.get(1)).set(false);
            ((BooleanSetting) settings.get(2)).set(true);
            ((BooleanSetting) settings.get(3)).set(true);
            if (!XRay.renderState(wet).is(Blocks.WATER) || XRay.renderState(bedrock) != bedrock || !XRay.renderState(lava).isAir())
                throw new AssertionError("Waterlogged terrain keeps only the selected fluid");
            path.set("原版剔除");
            if (!XRay.renderState(wet).isAir() || !XRay.renderState(bedrock).isAir() || XRay.renderState(ore) != ore)
                throw new AssertionError("Strict ore mode suppresses additional terrain");
            for (String marker : new String[]{"兼容方框", "兼容填充"}) {
                path.set(marker);
                if (BasaltClient.XRAY_ENABLED || XRay.renderState(stone) != stone || !settings.get(4).isVisible() || settings.get(2).isVisible())
                    throw new AssertionError("Marker mode restores terrain and scan controls");
            }
            path.set("自动兼容");
            if (XRay.renderState(bedrock) != bedrock || !XRay.renderState(stone).isAir()) throw new AssertionError("Auto preferences restored");
            module.disable();
            if (BasaltClient.XRAY_ENABLED || XRay.renderState(stone) != stone) throw new AssertionError("Disable restores terrain");
            checks += 10;
            BasaltClient.XRAY_ENABLED = false;
            if (Fullbright.lightColor(original) != original) throw new AssertionError("Vanilla lightmap should be untouched");
            light.enable();
            int gamma = Fullbright.lightColor(original);
            if ((gamma & 255) <= 8 || gamma >>> 24 != 128) throw new AssertionError("Gamma must brighten shadows and preserve alpha");
            mode.set("药水");
            if (Fullbright.lightColor(original) != 0x80FF7F3F || Fullbright.lightColor(0) != 0xFFFFFF)
                throw new AssertionError("Night vision should retain tint and handle black");
            mode.set("Luminance");
            if (Fullbright.lightColor(original) != 0x80FFFFFF) throw new AssertionError("Luminance must light every channel");
            BasaltClient.XRAY_ENABLED = true;
            mode.set("Gamma");
            if (Fullbright.lightColor(original) != 0x80FFFFFF) throw new AssertionError("Native XRay takes priority");
            BasaltClient.XRAY_ENABLED = false;
            if (Fullbright.lightColor(original) != gamma) throw new AssertionError("Disabling XRay should immediately restore Gamma");
            mode.set("Luminance");
            light.disable();
            mode.set("药水");
            if (Fullbright.lightColor(original) != original) throw new AssertionError("Disabled mode edits cannot leave white lighting");
            BasaltClient.XRAY_ENABLED = true;
            light.enable(); light.disable();
            if (Fullbright.lightColor(original) != 0x80FFFFFF) throw new AssertionError("Disabling night vision must preserve XRay");
            checks += 8;
        } finally {
            module.disable();
            light.disable();
            BasaltClient.XRAY_ENABLED = xray;
            Module.batchApplying = batch;
        }
        System.out.println("XRay policy checks passed: " + checks);
    }
}
