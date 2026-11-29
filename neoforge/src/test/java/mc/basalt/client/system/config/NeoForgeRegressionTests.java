package mc.basalt.client.system.config;

import net.neoforged.fml.loading.LoadingModList;

import java.util.List;
import java.util.Map;

/** 独立 JVM 中没有模组扫描阶段；为原版方块注册提供空的加载列表。 */
public final class NeoForgeRegressionTests {
    public static void main(String[] args) throws Exception {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        RegressionTests.main(args);
    }
}
