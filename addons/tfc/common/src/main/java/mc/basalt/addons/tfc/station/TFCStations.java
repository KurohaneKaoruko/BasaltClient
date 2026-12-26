package mc.basalt.addons.tfc.station;

import java.util.List;
import mc.basalt.client.system.modules.ai.AIScriptCatalog;
import mc.basalt.client.system.modules.ai.AIScriptCatalog.Definition;
import mc.basalt.client.system.modules.ai.AIScriptCatalog.IntParameter;
import mc.basalt.client.system.modules.ai.AIScriptCatalog.Text;

/** Registration is run only by the optional TFC addon's client setup. */
public final class TFCStations {
    private TFCStations() { }
    public static void register() {
        AIScriptCatalog.registerStation(definition("tfc_quern", new Text("群峦 · 自动磨矿", "TFC · Grind ore"),
                new Text("准星对准装有磨石的手磨。预先放入原料，或手持一组有研磨配方的材料。逐次研磨并取回产物。",
                        "Aim at a manual quern with a handstone. Preload it or hold one stack with a quern recipe. Grind and retrieve each result."),
                new Text("手持材料会整组装入，请先分好数量并留空背包和快捷栏。拒绝动力磨、已有产物或配方变化。",
                        "The whole held stack is inserted. Split it first and leave free inventory and hotbar space. Rejects powered querns, existing output or changed recipes."), 64, 16), QuernTask::new);
        AIScriptCatalog.registerStation(definition("tfc_smelt", new Text("群峦 · 坩埚冶炼", "TFC · Smelt metal"),
                new Text("手持可熔炼材料对准坩埚。达到配方温度后逐件加入，核对同种金属液的实际增量。",
                        "Hold smeltable material and face a crucible. Feed one item at a time at recipe temperature and verify the metal increase."),
                new Text("需自行供热并清空物品槽。仅接受空坩埚或同种纯金属，不混合金。任务停止后已投入的原料留在设备内。",
                        "Supply heat and clear all slots first. Empty or matching pure metal only. Material already loaded remains in the crucible on stop."), 64, 8), c -> new CrucibleTask(c, false));
        AIScriptCatalog.registerStation(definition("tfc_cast", new Text("群峦 · 自动灌模", "TFC · Fill molds"),
                new Text("手持空模具对准有熔液的坩埚，自动放入、等待灌满并取回。继续使用快捷栏中同类的空模具。",
                        "Hold an empty mold and face a crucible with molten metal. Insert, fill, retrieve and continue with matching empty hotbar molds."),
                new Text("保持供热，清空物品槽，每个快捷栏格限一个空模具。无法确认容量或金属不足时不投放。",
                        "Keep heating, clear the slots and use one mold per hotbar slot. Requires enough compatible liquid for a full mold."), 9, 1), c -> new CrucibleTask(c, true));
    }
    private static Definition definition(String id, Text name, Text help, Text safety, int max, int count) {
        return new Definition(id, name, help, safety, List.of(
                new IntParameter("radius", new Text("设备距离", "Station distance"), new Text("准星选定设备，任务不会自行移动。", "Aim at the station. Tasks stay in place."), new Text("格", "blocks"), 2, 4, 4),
                new IntParameter("limit", new Text("处理上限", "Processing limit"), new Text("按确认完成的原料或模具数计。", "Confirmed input items or filled molds."), new Text("件", "items"), 1, max, count),
                new IntParameter("seconds", new Text("时间上限", "Time limit"), new Text("包含等待加热与同步时间。", "Includes heating and synchronization."), new Text("秒", "seconds"), 30, 3600, 600)), false, false);
    }
}
