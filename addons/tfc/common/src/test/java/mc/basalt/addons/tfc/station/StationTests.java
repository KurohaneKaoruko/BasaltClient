package mc.basalt.addons.tfc.station;

import mc.basalt.client.system.modules.ai.AIScriptCatalog;
import mc.basalt.client.system.modules.ai.AIScriptTask;
import static mc.basalt.addons.tfc.station.StationPolicy.Result.*;

/** No world, external API or server required. Uses the same registration path as client setup. */
public final class StationTests {
    private static int checks;
    private StationTests() { }
    public static void run() {
        var before = AIScriptCatalog.all();
        check(before.stream().noneMatch(def -> def.kind().startsWith("tfc_")), "No TFC tasks in an unextended core");
        TFCStations.register();
        check(AIScriptCatalog.all().size() == before.size() + 3, "All station tasks registered by the addon");
        for (String id : new String[]{"tfc_quern", "tfc_smelt", "tfc_cast"}) {
            var definition = AIScriptCatalog.require(id);
            var values = definition.parse(definition.defaults());
            var config = new AIScriptTask.Config(id, values.radius(), values.limit(), values.seconds());
            check(config.station() && !config.expedition() && !definition.legacy(), "Station classification and defaults");
            check(definition.parameter("radius").maximum() == 4, "Fixed workstation reach");
            check(!definition.safety().zh().isBlank() && !definition.help().en().isBlank(), "Localized controls");
        }
        try { TFCStations.register(); throw new AssertionError("Duplicate registration accepted"); }
        catch (IllegalArgumentException expected) { check(AIScriptCatalog.all().size() == before.size() + 3, "Cannot replace active providers"); }
        check(StationPolicy.stone(.7, .86, .5) && !StationPolicy.stone(.5, .86, .5) && !StationPolicy.stone(.3, .6, .3), "Separate stone, input and base");
        for (int batch : new int[]{1, 2, 16, 64}) for (int output : new int[]{1, 2, 4, 16}) {
            check(StationPolicy.ground(batch, batch, output, 0, true) == WAIT, "Wait while grinding");
            check(StationPolicy.ground(batch, batch - 1, output, 0, false) == WAIT, "Input alone does not confirm grinding");
            check(StationPolicy.ground(batch, batch - 1, output, output, false) == CONFIRMED, "Exact recipe production");
            check(StationPolicy.ground(batch, batch - 2, output, output, false) == CHANGED, "Unexpected consumption");
        }
        for (int amount : new int[]{0, 11, 31, 1200}) for (int units : new int[]{1, 5, 37, 100, 144}) {
            check(StationPolicy.fits(amount, amount + units, units), "Exact capacity");
            check(!StationPolicy.fits(amount, amount + units - 1, units), "No overflow");
            check(StationPolicy.melted(amount, amount, units, true, false) == WAIT, "Wait for fluid sync");
            check(StationPolicy.melted(amount, amount + units, units, true, true) == WAIT, "Require consumed item");
            check(StationPolicy.melted(amount, amount + units, units, true, false) == CONFIRMED, "Real recipe yield");
            check(StationPolicy.melted(amount, amount + units, units, false, false) == CHANGED, "Different alloy");
            check(StationPolicy.poured(amount + units, amount, units, units - 1) == WAIT, "Partial mold");
            check(StationPolicy.poured(amount + units, amount, units, units) == CONFIRMED, "Exactly full mold and corresponding drain");
            check(StationPolicy.poured(amount + units, amount - 1, units, units) == CHANGED, "Unexplained drain");
        }
        check(!StationPolicy.fits(Integer.MAX_VALUE, Integer.MAX_VALUE, 1), "No capacity wraparound");
        System.out.println("TFC station checks passed: " + checks);
    }
    private static void check(boolean valid, String reason) { if (!valid) throw new AssertionError(reason); checks++; }
}
