package mc.basalt.addons.tfc.station;

import net.dries007.tfc.common.blockentities.CrucibleBlockEntity;
import net.dries007.tfc.common.blockentities.QuernBlockEntity;
import net.dries007.tfc.common.recipes.HeatingRecipe;
import net.dries007.tfc.common.recipes.QuernRecipe;
import net.dries007.tfc.common.component.mold.IMold;
import net.dries007.tfc.common.component.heat.HeatCapability;
import net.dries007.tfc.util.data.FluidHeat;
import net.neoforged.neoforge.fluids.FluidStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;

/** Version-specific TFC recipe, inventory and fluid access. */
final class StationAccess {
    private StationAccess() { }
    static ItemStack slot(QuernBlockEntity quern, int slot) {
        return quern.getInventory().getStackInSlot(slot);
    }
    static ItemStack grind(Level level, ItemStack stack) {
        var recipe = QuernRecipe.getRecipe(stack);
        return recipe == null || !recipe.matches(stack) ? ItemStack.EMPTY : recipe.assemble(stack.copy());
    }
    record Melt(Fluid fluid, int units, float temperature) { }
    static Melt melt(Level level, CrucibleBlockEntity pot, ItemStack stack) {
        if (stack.isEmpty() || !HeatCapability.has(stack) || stack.isDamageableItem() || IMold.get(stack) != null) return null;
        ItemStack single = stack.copy(); single.setCount(1);
        var recipe = HeatingRecipe.getRecipe(single);
        if (recipe == null) return null;
        if (!recipe.assembleItem(single).isEmpty()) return null;
        var result = recipe.assembleFluid(single);
        if (result.isEmpty() || !pot.containerInfo().canContainFluid(result)) return null;
        var heat = FluidHeat.get(result.getFluid());
        if (heat == null || heat == FluidHeat.unknown()) return null;
        return new Melt(result.getFluid(), result.getAmount(), recipe.getTemperature());
    }
    static int capacity(CrucibleBlockEntity pot) { return pot.containerInfo().fluidCapacity(); }
    static boolean pure(CrucibleBlockEntity pot, Fluid fluid) {
        var contents = pot.getAlloy().getContent();
        return contents.size() == 1 && contents.containsKey(fluid);
    }
    static Fluid liquid(CrucibleBlockEntity pot) {
        if (pot.getAlloy().isEmpty()) return null;
        var stack = pot.getAlloyResult();
        var heat = stack.isEmpty() ? null : FluidHeat.get(stack.getFluid());
        return heat == null || heat == FluidHeat.unknown() || pot.getTemperature() < heat.meltTemperature() ? null : stack.getFluid();
    }
    record Mold(int capacity, int filled) { }
    static Mold mold(ItemStack stack, Fluid liquid) {
        var mold = IMold.get(stack);
        if (mold == null || mold.getTanks() != 1 || mold.getTankCapacity(0) <= 0) return null;
        var content = mold.getFluidInTank(0);
        if (liquid != null && (content.isEmpty() ? !mold.isFluidValid(0, new FluidStack(liquid, 1)) : content.getFluid() != liquid)) return null;
        return new Mold(mold.getTankCapacity(0), content.getAmount());
    }
}
