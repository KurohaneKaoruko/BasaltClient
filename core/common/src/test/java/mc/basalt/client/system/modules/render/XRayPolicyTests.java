package mc.basalt.client.system.modules.render;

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
        System.out.println("XRay policy checks passed: " + checks);
    }
}
