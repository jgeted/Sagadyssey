package com.jgeted.sagadyssey.registry;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.structure.BuildingWandItem;
import com.jgeted.sagadyssey.npc.item.NpcCommandWandItem;
import com.jgeted.sagadyssey.npc.command.flag.SignalFlagItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    private ModItems() {}

    public static final DeferredRegister.Items REGISTRY = DeferredRegister.createItems(Sagadyssey.MOD_ID);

    public static final DeferredItem<BlockItem> TEST_BLOCK_ITEM = REGISTRY.registerSimpleBlockItem(ModBlocks.TEST_BLOCK);

    public static final DeferredItem<NpcCommandWandItem> NPC_COMMAND_WAND = REGISTRY.registerItem(
            "npc_command_wand", properties -> new NpcCommandWandItem(properties.stacksTo(1)));
    public static final DeferredItem<SignalFlagItem> FIELD_SIGNAL_FLAG = REGISTRY.registerItem(
            "field_signal_flag", properties -> new SignalFlagItem(properties.stacksTo(1), SignalFlagItem.Kind.FIELD));
    public static final DeferredItem<SignalFlagItem> JOINT_SIGNAL_FLAG = REGISTRY.registerItem(
            "joint_signal_flag", properties -> new SignalFlagItem(properties.stacksTo(1), SignalFlagItem.Kind.JOINT));
    public static final DeferredItem<SignalFlagItem> FORMATION_SIGNAL_FLAG = REGISTRY.registerItem(
            "formation_signal_flag", properties -> new SignalFlagItem(properties.stacksTo(1), SignalFlagItem.Kind.FORMATION));
    public static final DeferredItem<BuildingWandItem> BUILDING_WAND = REGISTRY.registerItem(
            "building_wand", properties -> new BuildingWandItem(properties.stacksTo(1)));
    public static final DeferredItem<Item> BLANK_BUILDING_PAPER = REGISTRY.registerItem(
            "blank_building_paper", Item::new);
}
