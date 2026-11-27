package com.jgeted.sagadyssey.core.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Mirror;

import java.util.HashMap;
import java.util.Map;

record BuildingDraft(String type, String name, int a, int b, int c, String material, String revision,
                     BlockPos anchor, int angle, Mirror mirror) {
    static final Codec<BuildingDraft> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("type").forGetter(BuildingDraft::type),
            Codec.STRING.fieldOf("name").forGetter(BuildingDraft::name),
            Codec.INT.fieldOf("a").forGetter(BuildingDraft::a),
            Codec.INT.fieldOf("b").forGetter(BuildingDraft::b),
            Codec.INT.fieldOf("c").forGetter(BuildingDraft::c),
            Codec.STRING.fieldOf("material").forGetter(BuildingDraft::material),
            Codec.STRING.fieldOf("revision").forGetter(BuildingDraft::revision),
            BlockPos.CODEC.fieldOf("anchor").forGetter(BuildingDraft::anchor),
            Codec.intRange(0, 270).fieldOf("angle").forGetter(BuildingDraft::angle),
            Mirror.CODEC.fieldOf("mirror").forGetter(BuildingDraft::mirror)
    ).apply(instance, BuildingDraft::new));

    static BuildingDraft get(ServerPlayer player) {
        return player.getData(BuildingSelection.DRAFTS.get()).get(player.level().dimension().identifier());
    }

    static void save(ServerPlayer player, BuildingDraft draft) {
        var drafts = new HashMap<>(player.getData(BuildingSelection.DRAFTS.get()));
        Identifier dimension = player.level().dimension().identifier();
        if (draft == null) drafts.remove(dimension);
        else drafts.put(dimension, draft);
        player.setData(BuildingSelection.DRAFTS.get(), Map.copyOf(drafts));
    }
}
