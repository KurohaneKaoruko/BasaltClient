package mc.basalt.client.system.config;

import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.api.distmarker.Dist;

import java.util.List;
import java.util.Map;

/** 独立 JVM 中没有加载器引导；提供空加载列表和不访问游戏窗口的运行端标记。 */
public final class NeoForgeRegressionTests {
    public static void main(String[] args) throws Exception {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        var dist = FMLLoader.class.getDeclaredField("dist");
        dist.setAccessible(true);
        dist.set(null, Dist.DEDICATED_SERVER);
        RegressionTests.main(args);
    }
}
