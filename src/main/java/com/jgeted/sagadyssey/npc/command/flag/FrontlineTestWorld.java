package com.jgeted.sagadyssey.npc.command.flag;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.npc.command.CommandGroupAttachments;
import com.jgeted.sagadyssey.npc.command.PlayerCommandData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.registry.ModItems;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.service.ServiceRelationshipData;
import com.jgeted.sagadyssey.social.service.ServiceStatus;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;
import java.util.Set;
import java.util.UUID;

/** Opt-in local training save. The commands are unavailable in regular worlds. */
@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class FrontlineTestWorld {
    static final String ALLY = "frontline_training_ally";
    static final String ENEMY = "frontline_training_enemy";
    private static final String BOW_SQUAD = "我方·弓队";
    private static final String ACTIVE = "frontline_training_active";
    private static final BlockPos ORIGIN = new BlockPos(0, -60, 0);
    static final BlockPos RESET_OFFSET = new BlockPos(-2, 0, -2);
    static final BlockPos START_OFFSET = new BlockPos(2, 0, -2);
    private static final String RESET = "saga frontline reset";
    private static final String START = "saga frontline start";

    private FrontlineTestWorld() {}

    private static boolean enabled(MinecraftServer server) {
        return Boolean.getBoolean("sagadyssey.frontlineSandbox") && !server.isDedicatedServer()
                && "frontline-training".equals(server.getWorldPath(LevelResource.ROOT).normalize().getFileName().toString());
    }

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        if (!Boolean.getBoolean("sagadyssey.frontlineSandbox")) return;
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("frontline")
                .requires(source -> enabled(source.getServer()) && source.getLevel().dimension() == Level.OVERWORLD
                        && MinecraftApi.hasPermission(source, 2))
                .then(Commands.literal("reset").executes(context -> execute(context.getSource(), true)))
                .then(Commands.literal("start").executes(context -> execute(context.getSource(), false)))));
    }

    private static int execute(CommandSourceStack source, boolean restore) {
        var level = source.getLevel();
        var owner = level.players().isEmpty() ? null : level.players().getFirst();
        if (owner == null) return 0;
        if (restore) {
            reset(level, owner, ORIGIN);
            positionPlayer(owner);
            instructions(owner);
        } else {
            start(level, ORIGIN);
            Sagadyssey.LOGGER.info("FRONTLINE_START");
            SquadSignals.tell(owner, "训练开始 · 敌方已行动。红色台按钮随时复原。");
        }
        return 1;
    }

    @SubscribeEvent
    public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !enabled(player.level().getServer())
                || player.level().dimension() != Level.OVERWORLD) return;
        var level = player.level();
        if (!(level.getBlockEntity(ORIGIN.offset(RESET_OFFSET)) instanceof CommandBlockEntity)) {
            reset(level, player, ORIGIN);
            positionPlayer(player);
        } else {
            var group = CommandGroupAttachments.get(player);
            var signals = SquadSignals.get(level.getServer());
            var draft = signals.access(player);
            if (draft.drafts.isEmpty() && group.memberCount(PlayerCommandData.MAIN_SQUAD) > 0) {
                group.squadIds().stream().filter(id -> BOW_SQUAD.equals(group.squadName(id)) && group.memberCount(id) > 0)
                        .findFirst().ifPresent(bow -> setDefaultDraft(signals, draft, ORIGIN, bow));
            }
            giveFlags(player);
        }
        instructions(player);
    }

    private static void positionPlayer(ServerPlayer player) {
        player.teleportTo(player.level(), 0.5, ORIGIN.getY(), -5.5, Set.of(), 0, 0, true);
    }

    @SubscribeEvent
    public static void retarget(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (!enabled(server)) return;
        var level = server.overworld();
        if (!level.players().isEmpty() && level.getGameTime() % 10 == 0) retarget(level, ORIGIN);
    }

    static void retarget(ServerLevel level, BlockPos origin) {
        var box = bounds(origin);
        int volleyPhase = (int) ((level.getGameTime() / 10) % 4);
        var allies = level.getEntitiesOfClass(NpcBase.class, box, npc -> npc.isAlive() && npc.getTags().contains(ALLY));
        for (Mob enemy : level.getEntitiesOfClass(Mob.class, box,
                mob -> mob.isAlive() && mob.getTags().contains(ENEMY) && mob.getTags().contains(ACTIVE))) {
            if (enemy instanceof AbstractSkeleton shooter) {
                var nearest = allies.stream().filter(npc -> shooter.distanceToSqr(npc) <= 20 * 20 && shooter.hasLineOfSight(npc))
                        .min(Comparator.comparingDouble(shooter::distanceToSqr)).orElse(null);
                if (nearest == null) {
                    shooter.stopUsingItem();
                    continue;
                }
                shooter.lookAt(EntityAnchorArgument.Anchor.EYES, nearest.getEyePosition());
                shooter.setYBodyRot(shooter.getYRot());
                if (volleyPhase == 0 && !shooter.isUsingItem()) shooter.startUsingItem(InteractionHand.MAIN_HAND);
                else if (volleyPhase == 2 && shooter.isUsingItem()) {
                    shooter.performRangedAttack(nearest, 1.0F);
                    shooter.stopUsingItem();
                }
            } else {
                var nearest = allies.stream().min(Comparator.comparingDouble(enemy::distanceToSqr)).orElse(null);
                if (enemy.getTarget() != nearest) enemy.setTarget(nearest);
            }
        }
    }

    static void reset(ServerLevel level, ServerPlayer player, BlockPos origin) {
        var signals = SquadSignals.get(level.getServer());
        signals.discard(player.getUUID());
        UUID principal = CharacterRegistry.currentId(player);
        var service = ServiceRelationshipData.get(level.getServer());
        for (var entity : level.getEntitiesOfClass(Mob.class, bounds(origin),
                mob -> mob.getTags().contains(ALLY) || mob.getTags().contains(ENEMY))) {
            if (entity instanceof NpcBase npc && npc.getTags().contains(ALLY)) {
                service.endActive(principal, npc.getCharacterId(), ServiceStatus.CANCELLED,
                        "训练场复原", level.getGameTime());
            }
            entity.discard();
        }
        level.getEntitiesOfClass(ItemEntity.class, bounds(origin), entity -> true).forEach(ItemEntity::discard);
        level.getEntitiesOfClass(AbstractArrow.class, bounds(origin), entity -> true).forEach(AbstractArrow::discard);
        var group = CommandGroupAttachments.get(player);
        group.resetForNewCharacter();

        pad(level, origin, -3, 8, Blocks.BLUE_CONCRETE);
        pad(level, origin, 3, 5, Blocks.LIGHT_BLUE_CONCRETE);
        pad(level, origin, -8, 3, Blocks.CYAN_CONCRETE);
        pad(level, origin, -3, 1, Blocks.WHITE_CONCRETE);
        pad(level, origin, 3, 0, Blocks.WHITE_CONCRETE);
        pad(level, origin, -3, 21, Blocks.RED_CONCRETE);
        pad(level, origin, 6, 24, Blocks.ORANGE_CONCRETE);
        console(level, origin.offset(RESET_OFFSET), RESET, Blocks.RED_CONCRETE, "一键复原");
        console(level, origin.offset(START_OFFSET), START, Blocks.GREEN_CONCRETE, "开场");

        group.renameActiveSquad("我方·盾队");
        for (int i = 0; i < 3; i++) {
            addAlly(level, player, origin.offset(-5 + 2 * i, 0, 8), NpcProfession.WARRIOR, "盾兵 " + (i + 1), true);
        }
        for (int i = 0; i < 3; i++) {
            var archer = addAlly(level, player, origin.offset(1 + 2 * i, 0, 5), NpcProfession.ARCHER, "弓手 " + (i + 1), false);
            archer.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
            archer.getPersonalInventory().setItem(0, new ItemStack(Items.ARROW, 24));
            group.select(archer.getCharacterId());
        }
        String bowSquad = group.createSquadFromSelection();
        group.renameActiveSquad(BOW_SQUAD);
        group.clearSelection();
        for (int i = 0; i < 2; i++) {
            var runner = addAlly(level, player, origin.offset(-9 + 2 * i, 0, 3), NpcProfession.WARRIOR, "机动兵 " + (i + 1), false);
            group.select(runner.getCharacterId());
        }
        group.createSquadFromSelection();
        group.renameActiveSquad("我方·机动队");
        group.clearSelection();

        for (int i = 0; i < 3; i++) {
            addEnemy(level, EntityType.SKELETON, origin.offset(-5 + 2 * i, 0, 21), "敌方·骷髅弓队 " + (i + 1), true);
            addEnemy(level, EntityType.ZOMBIE, origin.offset(4 + 2 * i, 0, 24), "敌方·僵尸队 " + (i + 1), false);
        }

        setDefaultDraft(signals, signals.access(player), origin, bowSquad);
        giveFlags(player);
        Sagadyssey.LOGGER.info("FRONTLINE_READY friendly=8 friendlySquads=3 enemy=6 enemySquads=2");
    }

    private static void setDefaultDraft(SquadSignals signals, SquadSignals.Session draft, BlockPos origin, String bowSquad) {
        draft.tactic = SignalTactic.VOLLEY;
        draft.single = PlayerCommandData.MAIN_SQUAD;
        signals.select(draft, PlayerCommandData.MAIN_SQUAD, true);
        signals.select(draft, bowSquad, true);
        draft.drafts.get(PlayerCommandData.MAIN_SQUAD).goal = origin.offset(-3, 0, 8);
        draft.drafts.get(PlayerCommandData.MAIN_SQUAD).ready = origin.offset(-3, 0, 1);
        draft.drafts.get(bowSquad).goal = origin.offset(3, 0, 5);
        draft.drafts.get(bowSquad).ready = origin.offset(3, 0, 0);
        draft.objective = origin.offset(-3, 0, 21);
    }

    private static void giveFlags(ServerPlayer player) {
        giveIfMissing(player, ModItems.JOINT_SIGNAL_FLAG.get());
        giveIfMissing(player, ModItems.FIELD_SIGNAL_FLAG.get());
    }

    static void start(ServerLevel level, BlockPos origin) {
        level.getEntitiesOfClass(Mob.class, bounds(origin), mob -> mob.getTags().contains(ENEMY))
                .forEach(mob -> {
                    mob.addTag(ACTIVE);
                    if (!(mob instanceof AbstractSkeleton)) mob.setNoAi(false);
                });
    }

    static AABB bounds(BlockPos origin) {
        return new AABB(origin.getX() - 30, origin.getY() - 6, origin.getZ() - 15,
                origin.getX() + 31, origin.getY() + 14, origin.getZ() + 45);
    }

    private static NpcBase addAlly(ServerLevel level, ServerPlayer player, BlockPos position,
                                  NpcProfession profession, String name, boolean shield) {
        var npc = new NpcBase(NpcEntityTypes.NPC_BASE.get(), level);
        npc.setCharacterId(UUID.randomUUID());
        npc.setNpcName(name);
        npc.setCustomName(Component.literal(name).withStyle(ChatFormatting.AQUA));
        npc.setCustomNameVisible(true);
        npc.setProfession(profession);
        npc.getPersonalInventory().clearContent();
        npc.setOwner(player);
        npc.setCommand(NpcCommand.STAY);
        npc.setPersistenceRequired();
        npc.addTag(ALLY);
        npc.snapTo(position.getX() + .5, position.getY(), position.getZ() + .5, 0, 0);
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        if (shield) npc.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        level.addFreshEntity(npc);
        ServiceRelationshipData.get(level.getServer()).beginVoluntaryEmployment(
                CharacterRegistry.currentId(player), npc.getCharacterId(), level.getGameTime());
        CommandGroupAttachments.registerNpc(player, npc);
        return npc;
    }

    private static void addEnemy(ServerLevel level, EntityType<? extends Mob> type, BlockPos position,
                                 String name, boolean shooter) {
        var mob = type.create(level, EntitySpawnReason.COMMAND);
        if (mob == null) throw new IllegalStateException("Unable to spawn " + name);
        mob.addTag(ENEMY);
        mob.setCustomName(Component.literal(name).withStyle(ChatFormatting.RED));
        mob.setCustomNameVisible(true);
        mob.setPersistenceRequired();
        mob.setNoAi(true);
        mob.snapTo(position.getX() + .5, position.getY(), position.getZ() + .5, 180, 0);
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.CARVED_PUMPKIN));
        if (shooter) mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        level.addFreshEntity(mob);
    }

    private static void pad(ServerLevel level, BlockPos origin, int x, int z, Block block) {
        for (int dx = -2; dx <= 2; dx++) {
            level.setBlockAndUpdate(origin.offset(x + dx, -1, z), block.defaultBlockState());
        }
    }

    private static void console(ServerLevel level, BlockPos pos, String command, Block color, String label) {
        level.setBlockAndUpdate(pos.below(), color.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.COMMAND_BLOCK.defaultBlockState());
        if (level.getBlockEntity(pos) instanceof CommandBlockEntity block) {
            block.getCommandBlock().setCommand(command);
            block.setChanged();
        }
        level.setBlockAndUpdate(pos.above(), Blocks.STONE_BUTTON.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR));
        BlockPos signPos = pos.south();
        level.setBlockAndUpdate(signPos.below(), color.defaultBlockState());
        level.setBlockAndUpdate(signPos, Blocks.OAK_SIGN.defaultBlockState());
        if (level.getBlockEntity(signPos) instanceof SignBlockEntity sign) {
            sign.updateText(text -> text.setMessage(1, Component.literal(label)), true);
            sign.updateText(text -> text.setMessage(1, Component.literal(label)), false);
        }
    }

    private static void giveIfMissing(ServerPlayer player, Item item) {
        if (!player.getInventory().contains(stack -> stack.is(item))) player.addItem(new ItemStack(item));
    }

    private static void instructions(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("前线训练场 · 红台：复原｜绿台：开场。敌人开场前静止。"));
        player.sendSystemMessage(Component.literal("背包有白旗和金旗。持金旗对空右键，已预填举盾还击，可直接发布。"));
    }
}
