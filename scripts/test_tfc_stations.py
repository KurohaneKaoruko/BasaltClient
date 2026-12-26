"""Run the shared TFC controllers with delayed inventory and device updates, without a client or server."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = 'mc.basalt.addons.tfc.station'
SOURCE = ROOT / 'addons/tfc/common/src/main/java' / PACKAGE.replace('.', '/')

# The real version-specific adapters are compiled separately against each upstream mod by Gradle.
STUBS = {
    'net.minecraft.world.level.material.Fluid': 'public class Fluid {}',
    'net.minecraft.world.InteractionHand': 'public enum InteractionHand { MAIN_HAND }',
    'net.minecraft.world.inventory.ClickType': 'public enum ClickType { SWAP }',
    'net.minecraft.core.BlockPos': '''public record BlockPos(int x, int y, int z) {
        public int getX() { return x; } public int getY() { return y; } public int getZ() { return z; }
        public static BlockPos containing(Vec3 v) { return new BlockPos(0, 0, 0); }
        public BlockPos immutable() { return this; }
    }''',
    'net.minecraft.world.phys.Vec3': '''public class Vec3 {
        public double x,y,z;
        public Vec3(double x,double y,double z) { this.x=x;this.y=y;this.z=z; }
        public Vec3 scale(double n) { return this; }
        public Vec3 add(Vec3 v) { return this; } public Vec3 add(double x,double y,double z) { return new Vec3(x,y,z); }
        public Vec3 subtract(Vec3 v) { return this; } public Vec3 normalize() { return this; }
        public double distanceToSqr(Vec3 v) { return 1; } public double horizontalDistanceSqr() { return 1; }
        public static Vec3 atLowerCornerOf(BlockPos pos) { return new Vec3(0,0,0); }
        public static Vec3 atCenterOf(BlockPos pos) { return new Vec3(.5,.5,.5); }
    }''',
    'net.minecraft.world.phys.HitResult': 'public class HitResult { public enum Type { BLOCK } }',
    'net.minecraft.world.phys.BlockHitResult': '''public record BlockHitResult(Vec3 getLocation) {
        public BlockPos getBlockPos() { return new BlockPos(0,0,0); }
        public HitResult.Type getType() { return HitResult.Type.BLOCK; }
    }''',
    'net.minecraft.world.level.ClipContext': '''public record ClipContext(Vec3 eye,Vec3 end,Block block,Fluid fluid,LocalPlayer player) {
        public enum Block { OUTLINE } public enum Fluid { ANY }
    }''',
    'net.minecraft.world.level.block.entity.BlockEntity': '''public class BlockEntity {
        public boolean isRemoved() { return false; } public BlockPos getBlockPos() { return new BlockPos(0,0,0); }
    }''',
    'net.minecraft.client.multiplayer.ClientLevel': '''public class ClientLevel {
        public BlockEntity device = new CrucibleBlockEntity(); public boolean loaded = true;
        public Vec3 hit = new Vec3(.7,.86,.5);
        public BlockEntity getBlockEntity(BlockPos p) { return device; }
        public boolean hasChunkAt(BlockPos p) { return loaded; }
        public ClientLevel getWorldBorder() { return this; } public boolean isWithinBounds(BlockPos p) { return true; }
        public BlockHitResult clip(ClipContext c) { return new BlockHitResult(hit); }
    }''',
    'net.minecraft.world.item.ItemStack': '''public record ItemStack(String getItem, int getCount, int filled) {
        public static final ItemStack EMPTY = new ItemStack("",0,0);
        public boolean isEmpty() { return getCount == 0; } public boolean is(String id) { return getItem.equals(id); }
        public ItemStack copy() { return this; } public int getMaxStackSize() { return 64; }
    }''',
    'net.minecraft.client.player.LocalPlayer': '''public class LocalPlayer {
        public final ObjectMenu inventoryMenu = new ObjectMenu(); public ObjectMenu containerMenu = inventoryMenu;
        public static class ObjectMenu { public ItemStack getCarried() { return ItemStack.EMPTY; } }
        public ItemStack[] items = new ItemStack[36]; public int selected;
        public LocalPlayer() { java.util.Arrays.fill(items,ItemStack.EMPTY); }
        public void closeContainer() { containerMenu = inventoryMenu; }
        public boolean onGround() { return true; } public boolean isShiftKeyDown() { return false; }
        public boolean isUsingItem() { return false; } public void swing(InteractionHand hand) { }
        public Vec3 getEyePosition() { return new Vec3(0,1,0); } public Vec3 getLookAngle() { return getEyePosition(); }
        public LocalPlayer getInventory() { return this; } public int getFreeSlot() { return 5; }
        public ItemStack getMainHandItem() { return items[selected]; } public ItemStack getItem(int slot) { return items[slot]; }
        public void setYRot(float v) {} public void setXRot(float v) {}
    }''',
    'net.minecraft.client.multiplayer.MultiPlayerGameMode': '''public class MultiPlayerGameMode {
        public int uses, swaps, lastSlot, lastBar;
        public void handleInventoryMouseClick(int id, int slot, int bar, ClickType type, LocalPlayer player) { swaps++; lastSlot=slot; lastBar=bar; }
        public MultiPlayerGameMode useItemOn(LocalPlayer p, InteractionHand hand, BlockHitResult hit) { uses++; return this; }
        public boolean consumesAction() { return true; }
    }''',
    'net.dries007.tfc.common.blockentities.CrucibleBlockEntity': '''public class CrucibleBlockEntity extends BlockEntity {
        public static final int SLOTS=10, SLOT_OUTPUT=9, SLOT_INPUT_START=0;
        public int amount, heat; public boolean pure = true;
        public CrucibleBlockEntity getAlloy() { return this; } public int getAmount() { return amount; }
        public float getTemperature() { return heat; }
    }''',
    'net.dries007.tfc.common.container.CrucibleContainer': '''public class CrucibleContainer extends LocalPlayer.ObjectMenu {
        public int containerId=1; public CrucibleBlockEntity owner;
        public java.util.List<Slot> slots = new java.util.ArrayList<>();
        public CrucibleContainer(CrucibleBlockEntity pot) { owner=pot; for(int i=0;i<10;i++) slots.add(new Slot()); }
        public CrucibleBlockEntity getBlockEntity() { return owner; } public boolean stillValid(LocalPlayer p) { return true; }
        public Slot getSlot(int i) { return slots.get(i); }
        public static class Slot {
            public ItemStack stack = ItemStack.EMPTY; public ItemStack getItem() { return stack; }
            public boolean hasItem() { return !stack.isEmpty(); } public boolean mayPlace(ItemStack item) { return true; }
            public boolean mayPickup(LocalPlayer p) { return true; } public int getMaxStackSize(ItemStack item) { return 1; }
        }
    }''',
    'net.dries007.tfc.common.blockentities.QuernBlockEntity': '''public class QuernBlockEntity extends BlockEntity {
        public static final int SLOT_INPUT=1, SLOT_OUTPUT=2;
        public ItemStack input=ItemStack.EMPTY, output=ItemStack.EMPTY;
        public boolean spinning, powered, broken; public boolean isGrinding() { return spinning; }
        public boolean isConnectedToNetwork() { return powered; } public boolean hasHandstone() { return !broken; }
        public boolean isItemValid(int i, ItemStack stack) { return true; }
    }''',
    'mc.basalt.client.system.modules.ai.AIScriptTask': 'public class AIScriptTask { public record Config(int radius, int limit) {} }',
    'mc.basalt.client.system.modules.ai.AIStationScript': '''public interface AIStationScript {
        record Progress(int quantity, String phase, String message, boolean terminal, boolean successful) {
            public static Progress active(int n, String phase, String message) { return new Progress(n,phase,message,false,false); }
        }
        Progress step(ClientLevel l,LocalPlayer p,MultiPlayerGameMode mode,Vec3 origin);
        default boolean owns(LocalPlayer p) { return false; } default void release(LocalPlayer p) {}
    }''',
    PACKAGE + '.StationAccess': '''class StationAccess {
        static final Fluid METAL = new Fluid();
        record Melt(Fluid fluid, int units, float temperature) {} record Mold(int capacity, int filled) {}
        static int capacity(CrucibleBlockEntity pot) { return 1000; }
        static Fluid liquid(CrucibleBlockEntity pot) { return pot.heat >= 900 ? METAL : null; }
        static boolean pure(CrucibleBlockEntity pot, Fluid fluid) { return pot.pure; }
        static Melt melt(ClientLevel l,CrucibleBlockEntity pot, ItemStack s) { return s.is("ore") ? new Melt(METAL,37,900) : null; }
        static Mold mold(ItemStack s,Fluid f) { return s.is("mold") ? new Mold(144,s.filled()) : null; }
        static ItemStack slot(QuernBlockEntity mill,int i) { return i==1 ? mill.input : mill.output; }
        static ItemStack grind(ClientLevel l,ItemStack s) { return s.is("ore") ? new ItemStack("dust",2,0) : ItemStack.EMPTY; }
    }''',
}
PROBE = '''public class StationProbe {
    static int checks;
    static void check(boolean ok) { if (!ok) throw new AssertionError("Step " + checks); checks++; }
    final LocalPlayer player = new LocalPlayer(); final ClientLevel level = new ClientLevel();
    final MultiPlayerGameMode mode = new MultiPlayerGameMode(); final Vec3 origin = new Vec3(0,0,0);
    final CrucibleBlockEntity pot = (CrucibleBlockEntity)level.device;
    final CrucibleContainer menu = new CrucibleContainer(pot);
    AIStationScript task;
    AIStationScript.Progress tick() { return task.step(level,player,mode,origin); }
    void open(boolean cast) { open(cast,1); }
    void open(boolean cast, int limit) {
        task = new CrucibleTask(new AIScriptTask.Config(4,limit),cast);
        player.items[0] = new ItemStack(cast ? "mold" : "ore", cast ? 1 : 3,0);
        check(!tick().terminal() && mode.uses==1);
        check(!tick().terminal() && mode.uses==1);
        player.containerMenu = menu;
        check(task.owns(player) && !tick().terminal());
    }
    void smelt(boolean rollback) {
        open(false);
        check(!tick().terminal() && mode.swaps==0);
        pot.heat = 905;
        check(!tick().terminal() && mode.swaps==1 && mode.lastSlot==0);
        for (int i=0;i<4;i++) check(!tick().terminal() && mode.swaps==1);
        player.items[0] = new ItemStack("ore",2,0); menu.getSlot(0).stack = new ItemStack("ore",1,0);
        check(!tick().terminal()); menu.getSlot(0).stack=ItemStack.EMPTY;
        check(!tick().terminal()); pot.amount=37;
        check(tick().quantity()==0 && mode.swaps==1);
        if (rollback) {
            pot.amount=0;
            var stopped=tick(); check(stopped.terminal() && !stopped.successful() && stopped.quantity()==0 && mode.swaps==1);
            return;
        }
        var done=tick(); check(done.successful() && done.quantity()==1 && mode.swaps==1);
        task.release(player); check(player.containerMenu==player.inventoryMenu);
    }
    void cast(boolean rollback) {
        pot.amount=200; pot.heat=901; open(true);
        check(!tick().terminal() && mode.lastSlot==9 && mode.swaps==1);
        player.items[0]=ItemStack.EMPTY; menu.getSlot(9).stack=new ItemStack("mold",1,100); pot.amount=100;
        check(!tick().terminal() && mode.swaps==1);
        menu.getSlot(9).stack=new ItemStack("mold",1,144); pot.amount=56;
        check(!tick().terminal() && mode.swaps==2);
        check(!tick().terminal() && mode.swaps==2);
        player.items[0]=menu.getSlot(9).stack; menu.getSlot(9).stack=ItemStack.EMPTY;
        check(tick().quantity()==0 && mode.swaps==2);
        if (rollback) {
            menu.getSlot(9).stack=player.items[0]; player.items[0]=ItemStack.EMPTY;
            var stopped=tick(); check(stopped.terminal() && !stopped.successful() && stopped.quantity()==0 && mode.swaps==2);
            return;
        }
        check(tick().successful() && mode.swaps==2);
    }
    void grind(boolean rollback) {
        QuernBlockEntity mill = new QuernBlockEntity(); level.device=mill;
        task = new QuernTask(new AIScriptTask.Config(4,1));
        player.items[0] = new ItemStack("ore",1,0);
        check(!tick().terminal() && mode.uses==1); check(!tick().terminal() && mode.uses==1);
        mill.input=player.items[0]; check(!tick().terminal() && mode.uses==1);
        player.items[0]=ItemStack.EMPTY; check(!tick().terminal() && mode.uses==1);
        check(!tick().terminal() && mode.uses==2);
        mill.spinning=true; check(!tick().terminal() && mode.uses==2);
        mill.spinning=false; mill.input=ItemStack.EMPTY; check(!tick().terminal());
        mill.output=new ItemStack("dust",2,0); level.hit=new Vec3(.04,.625,.5);
        check(!tick().terminal() && mode.uses==3);
        mill.output=ItemStack.EMPTY; check(!tick().terminal());
        player.items[1]=new ItemStack("dust",2,0); check(tick().quantity()==0 && mode.uses==3);
        if (rollback) {
            mill.output=player.items[1]; player.items[1]=ItemStack.EMPTY;
            var stopped=tick(); check(stopped.terminal() && !stopped.successful() && stopped.quantity()==0 && mode.uses==3);
            return;
        }
        check(tick().successful() && mode.uses==3);
    }
    void smeltBatch() {
        open(false, 5); pot.heat=905;
        for (int i=0;i<3;i++) {
            check(!tick().terminal() && mode.swaps==i+1 && mode.lastBar==0);
            player.items[0]=i<2 ? new ItemStack("ore",2-i,0) : ItemStack.EMPTY;
            pot.amount+=37;
            check(tick().quantity()==i);
            var result=tick(); check(result.quantity()==i+1 && result.successful()==(i==2));
        }
        check(mode.swaps==3 && pot.amount==111);
    }
    void castBatch() {
        open(true, 3); pot.amount=288; pot.heat=905;
        player.items[2]=new ItemStack("mold",1,20);
        player.items[4]=new ItemStack("mold",1,0);
        for(int bar : new int[]{0,4}) {
            check(!tick().terminal() && mode.lastSlot==9 && mode.lastBar==bar);
            player.items[bar]=ItemStack.EMPTY; menu.getSlot(9).stack=new ItemStack("mold",1,144);
            pot.amount-=144;
            check(!tick().terminal() && mode.lastBar==bar);
            player.items[bar]=menu.getSlot(9).stack; menu.getSlot(9).stack=ItemStack.EMPTY;
            check(!tick().terminal());
            var result=tick(); check(result.successful()==(bar==4) && result.quantity()==(bar==4 ? 2 : 1));
        }
        check(player.items[2].filled()==20 && mode.swaps==4);
    }
    void grindBatch(boolean breakStone) {
        QuernBlockEntity mill=new QuernBlockEntity(); level.device=mill;
        mill.input=new ItemStack("ore",3,0);
        task=new QuernTask(new AIScriptTask.Config(4,2));
        for(int i=0;i<2;i++) {
            level.hit=new Vec3(.7,.86,.5);
            if(i==1 && breakStone) {
                mill.broken=true;
                var stopped=tick(); check(stopped.terminal() && !stopped.successful() && stopped.quantity()==1 && mode.uses==2);
                return;
            }
            check(!tick().terminal() && mode.uses==i*2+1);
            mill.input=new ItemStack("ore",2-i,0); mill.output=new ItemStack("dust",2,0);
            level.hit=new Vec3(.04,.625,.5); check(!tick().terminal() && mode.uses==i*2+2);
            mill.output=ItemStack.EMPTY; player.items[1]=new ItemStack("dust",(i+1)*2,0);
            check(tick().quantity()==i);
            var result=tick(); check(result.successful()==(i==1) && result.quantity()==i+1);
        }
        check(mode.uses==4 && mill.input.getCount()==1);
    }
    void timeout() {
        open(false); pot.heat=901;
        check(!tick().terminal() && mode.swaps==1);
        for(int i=0;i<16;i++) check(!tick().terminal() && mode.swaps==1);
        var result=tick(); check(result.terminal() && !result.successful() && mode.swaps==1);
    }
    void reject(int condition) {
        open(false); pot.heat=950;
        switch(condition) {
            case 0 -> player.closeContainer();
            case 1 -> player.items[0]=new ItemStack("foreign",1,0);
            case 2 -> level.loaded=false;
            case 3 -> { pot.amount=100; pot.pure=false; }
            case 4 -> pot.amount=990;
            case 5 -> menu.getSlot(1).stack=new ItemStack("other",1,0);
            case 6 -> level.device=new CrucibleBlockEntity();
            case 7 -> player.containerMenu=new CrucibleContainer(pot);
            case 8 -> player.selected=1;
            case 9 -> player.items[0]=new ItemStack("ore",4,0);
        }
        var result=tick(); check(result.terminal() && !result.successful() && mode.swaps==0);
        task.release(player);
        if (condition==7) check(player.containerMenu!=player.inventoryMenu);
    }
    public static void main(String[] args) {
        for(boolean rollback : new boolean[]{false,true}) {
            new StationProbe().smelt(rollback); new StationProbe().cast(rollback); new StationProbe().grind(rollback);
            new StationProbe().grindBatch(rollback);
        }
        new StationProbe().smeltBatch(); new StationProbe().castBatch(); new StationProbe().timeout();
        for(int i=0;i<10;i++) new StationProbe().reject(i);
        System.out.println("TFC controller checks passed: " + checks);
    }
}'''


class StationControllerTests(unittest.TestCase):
    def test_station_steps(self):
        with tempfile.TemporaryDirectory(prefix='basalt-station-') as temp:
            root = Path(temp)
            imports = ''.join(f'import {name};\n' for name in STUBS if not name.startswith(PACKAGE))
            files = [SOURCE / (name + '.java') for name in ['StationTask', 'QuernTask', 'CrucibleTask', 'StationPolicy']]
            for name, source in {**STUBS, PACKAGE + '.StationProbe': PROBE}.items():
                package, _, simple = name.rpartition('.')
                path = root / (simple + '.java')
                path.write_text(f'package {package};\n{imports}{source}', encoding='utf-8')
                files.append(path)
            subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', root, *files], check=True)
            subprocess.run(['java', '-cp', root, PACKAGE + '.StationProbe'], check=True)


if __name__ == '__main__':
    unittest.main()
