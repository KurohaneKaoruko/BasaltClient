"""Headless probes for the actual loader registry guards; no Gradle, game, server, or save is started.

The Java API doubles deliberately emulate Minecraft's reentrant same-thread submission rule.
These probes verify guard logic, not Mixin application or live loader interoperability.
"""

import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
LOADERS = ("fabric", "neoforge", "fabric1201", "forge")
PACKAGE = "mc/basalt/client"


def method(source, signature):
    start = source.index(signature)
    opening = source.index("{", start)
    depth, end = 1, opening + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


STUBS = {
    "org/spongepowered/asm/mixin/Mixin.java": "package org.spongepowered.asm.mixin; public @interface Mixin { Class<?>[] value(); boolean remap() default true; }",
    "org/spongepowered/asm/mixin/Unique.java": "package org.spongepowered.asm.mixin; public @interface Unique {}",
    "org/spongepowered/asm/mixin/Shadow.java": "package org.spongepowered.asm.mixin; public @interface Shadow {}",
    "org/spongepowered/asm/mixin/Final.java": "package org.spongepowered.asm.mixin; public @interface Final {}",
    "org/spongepowered/asm/mixin/injection/At.java": "package org.spongepowered.asm.mixin.injection; public @interface At { String value(); String target() default \"\"; boolean remap() default true; }",
    "org/spongepowered/asm/mixin/injection/Inject.java": "package org.spongepowered.asm.mixin.injection; public @interface Inject { String[] method(); At at(); boolean cancellable() default false; }",
    "org/spongepowered/asm/mixin/injection/Redirect.java": "package org.spongepowered.asm.mixin.injection; public @interface Redirect { String[] method(); At at(); }",
    "org/spongepowered/asm/mixin/injection/callback/CallbackInfo.java": "package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfo { public boolean cancelled; public void cancel() { cancelled = true; } }",
    "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable.java": "package org.spongepowered.asm.mixin.injection.callback; public class CallbackInfoReturnable<T> extends CallbackInfo { public T value; public void setReturnValue(T value) { this.value = value; cancel(); } }",
    "net/minecraft/resources/ResourceLocation.java": "package net.minecraft.resources; public record ResourceLocation(String value) {}",
    "net/minecraft/network/chat/Component.java": "package net.minecraft.network.chat; public record Component(String value) { public static Component literal(String value) { return new Component(value); } }",
    "net/minecraft/network/Connection.java": "package net.minecraft.network; public class Connection { public boolean disconnected; public void disconnect(net.minecraft.network.chat.Component reason) { disconnected = true; } }",
    "net/minecraft/tags/TagKey.java": """package net.minecraft.tags;
        public record TagKey<T>(String name) {
            public static int hashes;
            @Override public int hashCode() { hashes++; return name.hashCode(); }
        }""",
    "net/minecraft/core/Holder.java": "package net.minecraft.core; public record Holder<T>(T value) {}",
    "net/minecraft/core/Registry.java": """package net.minecraft.core;
        import java.util.*; import java.util.stream.Stream;
        import net.minecraft.resources.ResourceLocation; import net.minecraft.tags.TagKey;
        public class Registry<T> {
            public final Map<ResourceLocation, T> values = new LinkedHashMap<>();
            public final Map<TagKey<T>, List<Holder<T>>> tags = new LinkedHashMap<>();
            public int restores;
            public T get(ResourceLocation key) { return values.get(key); }
            public boolean containsKey(ResourceLocation key) { return values.containsKey(key); }
            public int getId(T value) { return new ArrayList<>(values.values()).indexOf(value); }
            public Stream<Pair<TagKey<T>, List<Holder<T>>>> getTags() { return tags.entrySet().stream().map(e -> new Pair<>(e.getKey(), e.getValue())); }
            public Stream<TagKey<T>> getTagNames() { return tags.keySet().stream(); }
            public void bindTags(Map<TagKey<T>, List<Holder<T>>> values) { restores++; tags.clear(); tags.putAll(values); }
            public record Pair<A, B>(A getFirst, B getSecond) {}
        }""",
    "net/minecraft/core/RegistryAccess.java": """package net.minecraft.core;
        public record RegistryAccess(java.util.List<Registry<?>> values) {
            public java.util.stream.Stream<Entry> registries() { return values.stream().map(Entry::new); }
            public record Entry(Registry<?> value) {}
        }""",
    "net/minecraft/core/registries/BuiltInRegistries.java": "package net.minecraft.core.registries; public class BuiltInRegistries { public static final net.minecraft.core.Registry<net.minecraft.core.Registry<?>> REGISTRY = new net.minecraft.core.Registry<>(); }",
    "net/minecraft/world/level/block/Blocks.java": "package net.minecraft.world.level.block; public class Blocks { public static int rebuilds; public static void rebuildCache() { rebuilds++; } }",
    "net/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity.java": "package net.minecraft.world.level.block.entity; public class AbstractFurnaceBlockEntity { public static void invalidateCache() {} }",
    "it/unimi/dsi/fastutil/objects/Object2IntMap.java": """package it.unimi.dsi.fastutil.objects;
        public interface Object2IntMap<K> extends java.util.Map<K, Integer> {
            java.util.Set<Entry<K>> object2IntEntrySet();
            interface Entry<K> extends java.util.Map.Entry<K, Integer> { int getIntValue(); }
        }""",
    "net/fabricmc/fabric/impl/registry/sync/RegistrySyncManager.java": "package net.fabricmc.fabric.impl.registry.sync; public class RegistrySyncManager {}",
    "net/fabricmc/fabric/impl/registry/sync/RemapException.java": "package net.fabricmc.fabric.impl.registry.sync; public class RemapException extends Exception { public RemapException(String message) { super(message); } }",
    "net/fabricmc/fabric/impl/registry/sync/RemappableRegistry.java": "package net.fabricmc.fabric.impl.registry.sync; public interface RemappableRegistry { enum RemapMode { REMOTE, LOCAL } }",
    "net/minecraft/util/thread/BlockableEventLoop.java": """package net.minecraft.util.thread;
        import java.util.*; import java.util.concurrent.*; import java.util.function.Supplier;
        public class BlockableEventLoop<R extends Runnable> {
            public boolean sameThread = true, runningTask = true;
            public final List<Runnable> queue = new ArrayList<>();
            public boolean isSameThread() { return sameThread; }
            public <T> CompletableFuture<T> submit(Supplier<T> task) {
                if (!sameThread || runningTask) {
                    CompletableFuture<T> result = new CompletableFuture<>();
                    queue.add(() -> { try { result.complete(task.get()); } catch (Throwable failure) { result.completeExceptionally(failure); } });
                    return result;
                }
                return CompletableFuture.completedFuture(task.get());
            }
        }""",
    "net/minecraftforge/network/HandshakeHandler.java": "package net.minecraftforge.network; public class HandshakeHandler {}",
    "net/minecraftforge/registries/ForgeRegistry.java": """package net.minecraftforge.registries;
        import java.util.*; import net.minecraft.resources.ResourceLocation;
        public class ForgeRegistry {
            public static class Snapshot {
                public final Map<ResourceLocation, Integer> ids = new HashMap<>();
                public final Map<ResourceLocation, ResourceLocation> aliases = new HashMap<>(), overrides = new HashMap<>();
                public final Set<Integer> blocked = new HashSet<>();
            }
        }""",
    "net/minecraftforge/registries/RegistryManager.java": """package net.minecraftforge.registries;
        public class RegistryManager {
            public static final RegistryManager ACTIVE = new RegistryManager();
            public final java.util.Map<net.minecraft.resources.ResourceLocation, ForgeRegistry.Snapshot> snapshots = new java.util.HashMap<>();
            public java.util.Map<net.minecraft.resources.ResourceLocation, ForgeRegistry.Snapshot> takeSnapshot(boolean disk) { return snapshots; }
        }""",
    "net/neoforged/neoforge/network/handlers/ClientPayloadHandler.java": "package net.neoforged.neoforge.network.handlers; public class ClientPayloadHandler {}",
    "net/neoforged/neoforge/network/payload/FrozenRegistrySyncCompletedPayload.java": "package net.neoforged.neoforge.network.payload; public class FrozenRegistrySyncCompletedPayload { public static final FrozenRegistrySyncCompletedPayload INSTANCE = new FrozenRegistrySyncCompletedPayload(); }",
    "net/neoforged/neoforge/network/handling/IPayloadContext.java": "package net.neoforged.neoforge.network.handling; public interface IPayloadContext { net.minecraft.network.Connection connection(); void reply(net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload payload); }",
    "net/neoforged/neoforge/registries/RegistrySnapshot.java": """package net.neoforged.neoforge.registries;
        import java.util.*; import net.minecraft.resources.ResourceLocation;
        public class RegistrySnapshot {
            public final Map<Integer, ResourceLocation> ids = new HashMap<>();
            public final Map<ResourceLocation, ResourceLocation> aliases = new HashMap<>();
            public Map<Integer, ResourceLocation> getIds() { return ids; }
            public Map<ResourceLocation, ResourceLocation> getAliases() { return aliases; }
        }""",
    "net/neoforged/neoforge/registries/RegistryManager.java": """package net.neoforged.neoforge.registries;
        public class RegistryManager {
            public enum SnapshotType { SYNC_TO_CLIENT }
            public static final java.util.Map<net.minecraft.resources.ResourceLocation, RegistrySnapshot> snapshots = new java.util.HashMap<>();
            public static java.util.Map<net.minecraft.resources.ResourceLocation, RegistrySnapshot> takeSnapshot(SnapshotType type) { return snapshots; }
        }""",
}


PROBE = """package mc.basalt.client.session;
    import java.lang.reflect.*;
    import java.util.*;
    import java.util.concurrent.*;
    import java.util.function.Supplier;
    import net.minecraft.core.*;
    import net.minecraft.core.registries.BuiltInRegistries;
    import net.minecraft.network.Connection;
    import net.minecraft.resources.ResourceLocation;
    import net.minecraft.tags.TagKey;
    import net.minecraft.util.thread.BlockableEventLoop;
    import net.minecraft.world.level.block.Blocks;
    import org.spongepowered.asm.mixin.injection.callback.*;
    import it.unimi.dsi.fastutil.objects.Object2IntMap;
    public class SessionNetworkProbe {
        static int checks;
        static ResourceLocation id(String value) { return new ResourceLocation(value); }
        static void check(boolean value, String label) { checks++; if (!value) throw new AssertionError(label); }
        static Object invoke(Method method, Object receiver, Object... args) throws Throwable {
            method.setAccessible(true);
            try { return method.invoke(receiver, args); } catch (InvocationTargetException failure) { throw failure.getCause(); }
        }
        static void field(Class<?> owner, String name, Object receiver, Object value) throws Exception {
            Field field = owner.getDeclaredField(name); field.setAccessible(true); field.set(receiver, value);
        }
        static void tags() {
            Registry<String> registry = new Registry<>(); TagKey<String> key = new TagKey<>("sample");
            registry.tags.put(key, List.of(new Holder<>("stone")));
            RegistryAccess access = new RegistryAccess(List.of(registry));
            SessionRegistryTags.clear();
            SessionRegistryTags a = SessionRegistryTags.capture(access), b = SessionRegistryTags.capture(access);
            TagKey.hashes = 0;
            for (int i = 0; i < 2000; i++) { a.bind(); b.bind(); }
            check(TagKey.hashes == 0, "identical foreground/background packet bindings must not rescan tag contents");
            check(registry.restores == 0 && Blocks.rebuilds == 0, "unchanged tags never rebuild the global block cache");
            registry.tags.put(key, List.of(new Holder<>("dirt")));
            SessionRegistryTags changed = SessionRegistryTags.capture(access);
            a.bind(); check(registry.tags.get(key).get(0).value().equals("stone"), "a real tag difference still restores its own holders");
            changed.bind(); check(registry.tags.get(key).get(0).value().equals("dirt"), "genuine tag changes are not hidden by the fast path");
            registry.tags.put(key, List.of(new Holder<>("stone")));
            SessionRegistryTags equalButNonAdjacent = SessionRegistryTags.capture(access);
            int rebuilds = Blocks.rebuilds;
            a.bind(); equalButNonAdjacent.bind();
            check(Blocks.rebuilds == rebuilds, "non-adjacent equal snapshots do not introduce unnecessary cache rebuilds");
            SessionRegistryTags.clear();
        }
        static void contexts() {
            SessionManager manager = SessionManager.get();
            ClientSession foreground = new ClientSession(), background = new ClientSession();
            foreground.value = "foreground"; background.value = "background";
            manager.active = foreground; manager.bound = foreground.value;
            Runnable[] deferred = {null}; int[] calls = {0};
            manager.runOwned(background, () -> {
                check(manager.bound.equals("background"), "background action has its own bound world");
                manager.runOwned(foreground, () -> check(manager.bound.equals("foreground"), "nested foreground action binds the correct owner"));
                check(manager.bound.equals("background"), "nested actions restore the outer background context");
                deferred[0] = manager.backgroundTask(() -> {
                    check(manager.bound.equals("background"), "a deferred background task retains its original owner"); calls[0]++;
                });
            });
            check(manager.active == foreground && manager.bound.equals("foreground"), "temporary AI context never promotes the background account");
            deferred[0].run();
            check(calls[0] == 1 && manager.bound.equals("foreground"), "deferred work restores the foreground when it finishes");
            RuntimeException expected = new IllegalStateException("probe");
            try { manager.runOwned(background, () -> { throw expected; }); throw new AssertionError("failure swallowed"); }
            catch (RuntimeException failure) { check(failure == expected, "context restoration preserves the original failure"); }
            check(manager.bound.equals("foreground") && manager.context.get() == null, "failed background actions cannot leave Minecraft bound to the wrong account");
            background.closed = true; deferred[0].run();
            check(calls[0] == 1, "queued callbacks from a closed background connection remain inert");
            manager.active = null;
        }
        static class Ids extends LinkedHashMap<ResourceLocation, Integer> implements Object2IntMap<ResourceLocation> {
            public Set<Object2IntMap.Entry<ResourceLocation>> object2IntEntrySet() {
                Set<Object2IntMap.Entry<ResourceLocation>> result = new LinkedHashSet<>();
                for (var pair : entrySet()) result.add(new IntEntry(pair.getKey(), pair.getValue()));
                return result;
            }
        }
        record IntEntry(ResourceLocation getKey, Integer getValue) implements Object2IntMap.Entry<ResourceLocation> {
            public int getIntValue() { return getValue; }
            public Integer setValue(Integer value) { throw new UnsupportedOperationException(); }
        }
        static void rejected(Method method, Object... args) throws Throwable {
            try { invoke(method, null, args); throw new AssertionError("unsafe remap accepted"); }
            catch (net.fabricmc.fabric.impl.registry.sync.RemapException expected) { checks++; }
        }
        static void fabric(String loader) throws Throwable {
            Class<?> mixin = Class.forName("mc.basalt.client.mixin.session.FabricRegistrySessionMixin");
            Method guard = mixin.getDeclaredMethod("basalt$sessionsKeepRegistryIds", Map.class,
                    net.fabricmc.fabric.impl.registry.sync.RemappableRegistry.RemapMode.class, CallbackInfo.class);
            var remote = net.fabricmc.fabric.impl.registry.sync.RemappableRegistry.RemapMode.REMOTE;
            Registry<String> registry = new Registry<>(); registry.values.put(id("stone"), "stone"); registry.values.put(id("dirt"), "dirt");
            BuiltInRegistries.REGISTRY.values.put(id("block"), registry);
            Ids ids = new Ids(); ids.put(id("stone"), 0); ids.put(id("dirt"), 1);
            Map<ResourceLocation, Object2IntMap<ResourceLocation>> map = Map.of(id("block"), ids);
            SessionManager manager = SessionManager.get();
            manager.connections.clear(); manager.connections.put(new Connection(), new ClientSession());
            CallbackInfo nativePath = new CallbackInfo(); invoke(guard, null, map, remote, nativePath);
            check(!nativePath.cancelled, "ordinary single-account remapping remains on Fabric's native path");
            manager.connections.put(new Connection(), new ClientSession());
            CallbackInfo same = new CallbackInfo(); invoke(guard, null, map, remote, same);
            check(same.cancelled, "verified shared IDs skip a redundant process-global remap");
            ids.put(id("stone"), 1); rejected(guard, map, remote, new CallbackInfo());
            ids.put(id("unknown"), 0); rejected(guard, map, remote, new CallbackInfo());
            rejected(guard, Map.of(id("unknown-registry"), ids), remote, new CallbackInfo());
            rejected(guard, null, remote, new CallbackInfo());
            if (!loader.equals("fabric1201")) return;
            Method submit = mixin.getDeclaredMethod("basalt$sessionsSubmitRegistrySync", BlockableEventLoop.class, Supplier.class);
            BlockableEventLoop<Runnable> executor = new BlockableEventLoop<>(); int[] calls = {0};
            CompletableFuture<?> original = executor.submit(() -> ++calls[0]);
            check(!original.isDone() && executor.queue.size() == 1, "original same-thread reentrant submit queues work that a blocking receivePacket cannot run");
            executor.queue.clear();
            CompletableFuture<?> completed = (CompletableFuture<?>) invoke(submit, null, executor, (Supplier<Integer>) () -> ++calls[0]);
            check(completed.isDone() && completed.join().equals(1) && executor.queue.isEmpty(), "managed same-thread registry sync completes without waiting on itself");
            CompletableFuture<?> failed = (CompletableFuture<?>) invoke(submit, null, executor, (Supplier<Integer>) () -> { throw new IllegalStateException(); });
            check(failed.isCompletedExceptionally(), "same-thread errors still reach Fabric's normal future error handler");
            executor.sameThread = false;
            CompletableFuture<?> queued = (CompletableFuture<?>) invoke(submit, null, executor, (Supplier<Integer>) () -> ++calls[0]);
            check(!queued.isDone() && executor.queue.size() == 1, "Netty still hands registry work to the client instead of running it off-thread");
            executor.queue.remove(0).run(); check(queued.join().equals(2), "off-thread work runs once when the client drains it");
        }
        LOADER_PROBE
        public static void main(String[] args) throws Throwable {
            tags(); contexts(); RUN_LOADER
            System.out.println(args[0] + " session network checks passed: " + checks);
        }
    }
"""

FORGE_PROBE = """static void forge() throws Throwable {
    Class<?> type = Class.forName("mc.basalt.client.mixin.session.ForgeRegistrySessionMixin");
    Object mixin = new mc.basalt.client.mixin.session.ForgeRegistrySessionMixin() {};
    Method guard = type.getDeclaredMethod("basalt$sessionsReuseRegistries", CallbackInfoReturnable.class);
    Connection owner = new Connection(), foreground = new Connection();
    SessionManager manager = SessionManager.get(); manager.connections.put(owner, new ClientSession()); manager.connections.put(foreground, new ClientSession());
    field(type, "manager", mixin, owner);
    var current = new net.minecraftforge.registries.ForgeRegistry.Snapshot(); current.ids.put(id("stone"), 0);
    var incoming = new net.minecraftforge.registries.ForgeRegistry.Snapshot(); incoming.ids.putAll(current.ids);
    net.minecraftforge.registries.RegistryManager.ACTIVE.snapshots.put(id("block"), current);
    field(type, "registrySnapshots", mixin, Map.of(id("block"), incoming));
    var equal = new CallbackInfoReturnable<Boolean>(); invoke(guard, mixin, equal);
    check(equal.cancelled && equal.value, "equal Forge snapshots complete without injecting global object holders");
    incoming.aliases.put(id("alias"), id("stone"));
    var different = new CallbackInfoReturnable<Boolean>(); invoke(guard, mixin, different);
    check(different.cancelled && !different.value && owner.disconnected && !foreground.disconnected, "different Forge aliases reject only their owner before any global remap");
    incoming.aliases.clear(); incoming.blocked.add(1); owner.disconnected = false;
    var blocked = new CallbackInfoReturnable<Boolean>(); invoke(guard, mixin, blocked);
    check(blocked.cancelled && !blocked.value && owner.disconnected, "blocked-ID differences fail closed too");
    manager.connections.remove(foreground);
    var nativePath = new CallbackInfoReturnable<Boolean>(); invoke(guard, mixin, nativePath);
    check(!nativePath.cancelled, "normal single-account Forge handshake remains native");
}"""

NEOFORGE_PROBE = """static void neoforge() throws Throwable {
    Class<?> type = Class.forName("mc.basalt.client.mixin.session.NeoForgeRegistrySessionMixin");
    Method guard = type.getDeclaredMethod("basalt$sessionsKeepRegistryIds", net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload.class,
            net.neoforged.neoforge.network.handling.IPayloadContext.class, CallbackInfo.class);
    Connection owner = new Connection(), foreground = new Connection();
    SessionManager manager = SessionManager.get(); manager.connections.put(owner, new ClientSession()); manager.connections.put(foreground, new ClientSession());
    int[] replies = {0};
    var context = new net.neoforged.neoforge.network.handling.IPayloadContext() {
        public Connection connection() { return owner; }
        public void reply(net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload payload) { replies[0]++; }
    };
    var payload = net.neoforged.neoforge.network.payload.FrozenRegistrySyncCompletedPayload.INSTANCE;
    var current = new net.neoforged.neoforge.registries.RegistrySnapshot(); current.ids.put(0, id("stone"));
    var incoming = new net.neoforged.neoforge.registries.RegistrySnapshot(); incoming.ids.putAll(current.ids);
    net.neoforged.neoforge.registries.RegistryManager.snapshots.put(id("block"), current);
    Set<ResourceLocation> missing = new HashSet<>();
    Map<ResourceLocation, net.neoforged.neoforge.registries.RegistrySnapshot> pending = new HashMap<>();
    field(type, "toSynchronize", null, missing); field(type, "synchronizedRegistries", null, pending);
    pending.put(id("block"), incoming);
    var same = new CallbackInfo(); invoke(guard, null, payload, context, same);
    check(same.cancelled && replies[0] == 1 && pending.isEmpty(), "verified NeoForge mappings acknowledge without applying a second global snapshot");
    incoming.ids.put(0, id("dirt")); pending.put(id("block"), incoming);
    var different = new CallbackInfo(); invoke(guard, null, payload, context, different);
    check(different.cancelled && owner.disconnected && !foreground.disconnected && replies[0] == 1, "NeoForge ID mismatch rejects the owner without falling into revertToFrozen");
    missing.add(id("missing")); owner.disconnected = false;
    invoke(guard, null, payload, context, new CallbackInfo());
    check(owner.disconnected && missing.isEmpty(), "incomplete registry sync fails closed and clears handshake state");
    manager.connections.remove(foreground);
    var nativePath = new CallbackInfo(); invoke(guard, null, payload, context, nativePath);
    check(!nativePath.cancelled, "single-account NeoForge handshake and validation remain native");
}"""


class SessionNetworkTests(unittest.TestCase):
    def test_loader_guard_registration_and_serial_admission(self):
        configs = {
            "fabric": "basalt-client.sessions.mixins.json",
            "fabric1201": "basalt-client-fabric1201.mixins.json",
            "neoforge": "basalt-client-neoforge.mixins.json",
            "forge": "basalt-client-forge.mixins.json",
        }
        for loader in LOADERS:
            with self.subTest(loader=loader):
                root = ROOT / "core" / loader / "src/main"
                config = json.loads((root / "resources" / configs[loader]).read_text(encoding="utf-8"))
                name = "FabricRegistrySessionMixin" if loader.startswith("fabric") else f"{loader.capitalize() if loader == 'forge' else 'NeoForge'}RegistrySessionMixin"
                self.assertTrue(any(entry.split(".")[-1] == name for entry in config["client"]))
                source = (root / "java" / PACKAGE / "session/SessionManager.java").read_text(encoding="utf-8")
                guard = "clients.stream().anyMatch(session -> session.joinCompletion != null)"
                self.assertIn(guard, method(source, "public boolean canConnect("))
                join = method(source, "void join(")
                self.assertLess(join.index(guard), join.index("connectSession("))

    def test_real_loader_guards_and_tag_snapshots_with_api_doubles(self):
        java_home = Path(os.environ.get("JAVA_HOME", "")) / "bin"
        javac = str(java_home / "javac.exe") if (java_home / "javac.exe").is_file() else shutil.which("javac")
        java = str(java_home / "java.exe") if (java_home / "java.exe").is_file() else shutil.which("java")
        if not javac or not java:
            self.skipTest("A Java 17+ JDK is required for the isolated Java source probes")
        temp_parent = Path(tempfile.gettempdir()) / "opencode"
        with tempfile.TemporaryDirectory(prefix="basalt-session-network-", dir=temp_parent if temp_parent.is_dir() else None) as temp:
            for loader in LOADERS:
                with self.subTest(loader=loader):
                    root = Path(temp) / loader
                    root.mkdir()
                    source_root = ROOT / "core" / loader / "src/main/java"
                    manager = (source_root / PACKAGE / "session/SessionManager.java").read_text(encoding="utf-8")
                    callbacks = "\n".join(method(manager, signature) for signature in (
                        "public boolean sharesRegistries(", "public void rejectRegistrySync(",
                        "private void inSession(", "public Runnable backgroundTask(",
                    ))
                    sources = dict(STUBS)
                    sources[f"{PACKAGE}/session/SessionManager.java"] = """package mc.basalt.client.session;
                        import java.util.*; import net.minecraft.network.Connection; import net.minecraft.network.chat.Component;
                        public class SessionManager {
                            static final SessionManager INSTANCE = new SessionManager();
                            final Map<Connection, ClientSession> connections = new HashMap<>();
                            final Compatibility compatibility = new Compatibility();
                            final ThreadLocal<ClientSession> context = new ThreadLocal<>();
                            ClientSession active;
                            String bound;
                            public static SessionManager get() { return INSTANCE; }
                            private void requestClose(ClientSession session, String reason) { session.disconnectQueued.set(true); }
                            private void requireClientThread() {}
                            private void capture(ClientSession session) { session.value = bound; }
                            private void bind(ClientSession session) { bound = session.value; }
                            private void restoreLauncher() { bound = null; }
                            void runOwned(ClientSession owner, Runnable task) { inSession(owner, task); }
                            CALLBACKS
                        }
                        class ClientSession { boolean closed; String value; final java.util.concurrent.atomic.AtomicBoolean disconnectQueued = new java.util.concurrent.atomic.AtomicBoolean(); }
                        class Compatibility { boolean admitting() { return false; } }
                    """.replace("CALLBACKS", callbacks)
                    loader_probe = FORGE_PROBE if loader == "forge" else NEOFORGE_PROBE if loader == "neoforge" else ""
                    run = f"{loader}();" if loader in ("forge", "neoforge") else "fabric(args[0]);"
                    sources[f"{PACKAGE}/session/SessionNetworkProbe.java"] = PROBE.replace("LOADER_PROBE", loader_probe).replace("RUN_LOADER", run)
                    generated = []
                    for relative, text in sources.items():
                        target = root / relative
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_text(text, encoding="utf-8")
                        generated.append(str(target))
                    mixin = "FabricRegistrySessionMixin" if loader.startswith("fabric") else "ForgeRegistrySessionMixin" if loader == "forge" else "NeoForgeRegistrySessionMixin"
                    actual = [source_root / PACKAGE / "session/SessionRegistryTags.java", source_root / PACKAGE / f"mixin/session/{mixin}.java"]
                    compiled = subprocess.run([javac, "--release", "17", "-proc:none", "-d", str(root / "classes"), *generated, *map(str, actual)], capture_output=True, text=True, timeout=60)
                    self.assertEqual(compiled.returncode, 0, compiled.stdout + compiled.stderr)
                    result = subprocess.run([java, "-cp", str(root / "classes"), "mc.basalt.client.session.SessionNetworkProbe", loader], capture_output=True, text=True, timeout=30)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
                    print(result.stdout.strip())


if __name__ == "__main__":
    unittest.main()
