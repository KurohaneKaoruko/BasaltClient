package mc.basalt.client.system.modules.render;

import mc.basalt.client.BasaltClient;
import mc.basalt.client.system.modules.Module;
import mc.basalt.client.system.settings.ModeSetting;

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
        if (!XRayScanPolicy.nativeMode("自动兼容", false) || XRayScanPolicy.nativeMode("自动兼容", true))
            throw new AssertionError("Auto mode must avoid replacement chunk builders");
        checks++;
        for (boolean optimized : new boolean[]{false, true}) {
            if (!XRayScanPolicy.nativeMode("原版剔除", optimized)
                    || XRayScanPolicy.nativeMode("兼容方框", optimized) || XRayScanPolicy.nativeMode("兼容填充", optimized))
                throw new AssertionError("Explicit modes retain their distinct render paths");
            checks++;
        }
        boolean batch = Module.batchApplying, xray = BasaltClient.XRAY_ENABLED;
        Module.batchApplying = true;
        Fullbright light = new Fullbright();
        ModeSetting mode = (ModeSetting) light.getSettings().get(0);
        int original = 0x80201008;
        try {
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
            light.disable();
            BasaltClient.XRAY_ENABLED = xray;
            Module.batchApplying = batch;
        }
        System.out.println("XRay policy checks passed: " + checks);
    }
}
