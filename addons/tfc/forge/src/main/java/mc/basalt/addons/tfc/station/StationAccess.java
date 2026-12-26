package mc.basalt.addons.tfc.station;

import net.dries007.tfc.common.blockentities.CrucibleBlockEntity;
import net.dries007.tfc.common.blockentities.QuernBlockEntity;
import net.dries007.tfc.common.recipes.HeatingRecipe;
import net.dries007.tfc.common.recipes.QuernRecipe;
import net.dries007.tfc.common.capabilities.MoldLike;
import net.dries007.tfc.common.capabilities.Capabilities;
import net.dries007.tfc.common.capabilities.heat.HeatCapability;
import net.dries007.tfc.common.recipes.inventory.ItemStackInventory;
import net.dries007.tfc.util.Metal;
import net.minecraftforge.fluids.FluidStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;

/** Version-specific TFC recipe, inventory and fluid access. */
final class StationAccess {
    private StationAccess() { }
    static ItemStack slot(QuernBlockEntity quern, int slot) {
        return quern.getCapability(Capabilities.ITEM).map(handler -> handler.getStackInSlot(slot)).orElse(ItemStack.EMPTY);
    }
    static ItemStack grind(Level level, ItemStack stack) {
        var input = new ItemStackInventory(stack.copy());
        var recipe = QuernRecipe.getRecipe(level, input);
        return recipe == null || !recipe.matches(input, level) ? ItemStack.EMPTY : recipe.assemble(input, level.registryAccess());
    }
    record Melt(Fluid fluid, int units, float temperature) { }
    static Melt melt(Level level, CrucibleBlockEntity pot, ItemStack stack) {
        if (stack.isEmpty() || !HeatCapability.has(stack) || stack.isDamageableItem() || MoldLike.get(stack) != null) return null;
        ItemStack single = stack.copy(); single.setCount(1);
        var recipe = HeatingRecipe.getRecipe(single);
        if (recipe == null) return null;
        var input = new ItemStackInventory(single);
        if (!recipe.assemble(input, level.registryAccess()).isEmpty()) return null;
        var result = recipe.assembleFluid(input);
        if (result.isEmpty() || Metal.get(result.getFluid()) == null || Metal.get(result.getFluid()) == Metal.unknown()) return null;
        return new Melt(result.getFluid(), result.getAmount(), recipe.getTemperature());
    }
    static int capacity(CrucibleBlockEntity pot) { return pot.getAlloy().getMaxUnits(); }
    static boolean pure(CrucibleBlockEntity pot, Fluid fluid) {
        var contents = pot.getAlloy().getMetals();
        return contents.size() == 1 && contents.containsKey(Metal.get(fluid));
    }
    static Fluid liquid(CrucibleBlockEntity pot) {
        if (pot.getAlloy().isEmpty()) return null;
        var metal = pot.getAlloy().getResult(pot.getLevel());
        return metal == null || metal == Metal.unknown() || pot.getTemperature() < metal.getMeltTemperature() ? null : metal.getFluid();
    }
    record Mold(int capacity, int filled) { }
    static Mold mold(ItemStack stack, Fluid liquid) {
        var mold = MoldLike.get(stack);
        if (mold == null || mold.getTanks() != 1 || mold.getTankCapacity(0) <= 0) return null;
        var content = mold.getFluidInTank(0);
        if (liquid != null && (content.isEmpty() ? !mold.isFluidValid(0, new FluidStack(liquid, 1)) : content.getFluid() != liquid)) return null;
        return new Mold(mold.getTankCapacity(0), content.getAmount());
    }
}
