package com.jgeted.sagadyssey.npc.command.flag;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-side connection between flag input and the installed military command provider. */
public interface MilitaryFlagControl {
    record Unit(String id, String name, int count) {}
    record Receipt(UUID id, long sequence, SignalTactic.Action action) {}
    enum Readiness { AT_POST, FIGHTING, WAITING, REVIEW }
    record Report(UUID body, Readiness readiness) {}
    @FunctionalInterface
    interface PreparedOrder { Receipt issue(); }

    interface Provider {
        Optional<MilitaryFlagControl> forPlayer(ServerPlayer player);
        boolean mobilized(NpcBase npc);
        boolean shieldRaised(NpcBase npc);
    }

    static void bind(MinecraftServer server, Provider provider) { ProviderRegistry.WORLDS.put(server, provider); }
    static void unbind(MinecraftServer server) { ProviderRegistry.WORLDS.remove(server); }
    static Optional<MilitaryFlagControl> forPlayer(ServerPlayer player) {
        var provider = ProviderRegistry.WORLDS.get(player.level().getServer());
        return provider == null ? Optional.empty() : provider.forPlayer(player);
    }
    static boolean mobilized(NpcBase npc) {
        if (!(npc.level() instanceof ServerLevel level)) return false;
        var provider = ProviderRegistry.WORLDS.get(level.getServer());
        return provider != null && provider.mobilized(npc);
    }
    static boolean shieldRaised(NpcBase npc) {
        if (!(npc.level() instanceof ServerLevel level)) return false;
        var provider = ProviderRegistry.WORLDS.get(level.getServer());
        return provider != null && provider.shieldRaised(npc);
    }

    final class ProviderRegistry {
        private static final Map<MinecraftServer, Provider> WORLDS =
                java.util.Collections.synchronizedMap(new WeakHashMap<>());
        private ProviderRegistry() {}
    }

    List<Unit> units();
    String name(String id);
    String status(String id);
    String unitOf(NpcBase npc);
    List<NpcBase> visibleRoster(String id);
    boolean stillMember(String id, NpcBase npc);
    PreparedOrder prepare(String id, SignalTactic.Action action, BlockPos point, boolean file, BlockPos bearingPoint);
    boolean stillLatest(String id, Receipt receipt);
    long sequence(String id);
    List<Report> reports(String id, Receipt receipt);
    boolean hostile(NpcBase ally, NpcBase other);
    int merge(String receiving, String giving);
}
