package com.jgeted.sagadyssey.social.war.adapter.minecraft;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.npc.command.flag.SignalFlagControls;
import com.jgeted.sagadyssey.registry.ModItems;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.faction.FactionRegistry;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.npc.registry.NpcEntityTypes;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.service.ServiceRelationshipData;
import com.jgeted.sagadyssey.social.war.api.WarLoadout;
import com.jgeted.sagadyssey.social.war.domain.WarMusterEntry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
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
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The launcher provides a fresh copy of the complete original war save on every reset. */
@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class FrontlineWarSandbox {
    private static final String RESET = "saga frontline reset";
    private static final String START = "saga frontline start";
    private static final BlockPos RESET_BLOCK = new BlockPos(10, 80, 31);
    private static final BlockPos START_BLOCK = new BlockPos(14, 80, 31);
    private static final String MARKER = "frontline-reset.request";
    private static final String ARMY = "B";
    private static final String SHIELDS = "练习盾队";
    private static final String BOWS = "练习弓队";
    private static final String FIXTURE_TAG = "frontline_war_fixture";
    private static final Map<MinecraftServer, Training> TRAINING = new WeakHashMap<>();

    private static final class Training {
        ServerPlayer player;
        final List<NpcBase> shields = new ArrayList<>();
        final List<NpcBase> archers = new ArrayList<>();
        final Set<UUID> submitted = new HashSet<>();
        boolean ready;
        Training(ServerPlayer player) { this.player = player; }
    }

    private FrontlineWarSandbox() {}

    static boolean isFixture(MinecraftServer server) {
        if (!Boolean.getBoolean("sagadyssey.frontlineWarSandbox") || !server.isDedicatedServer()) return false;
        var world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        return world.endsWith("Server/world") && world.getParent().getParent().getFileName().toString()
                .matches("[0-9]{8}-[0-9]{6}-skirmish-[0-9a-f]{8}");
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        if (!Boolean.getBoolean("sagadyssey.frontlineWarSandbox")) return;
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("frontline")
                .requires(source -> isFixture(source.getServer()) && source.getLevel().dimension().equals(Level.OVERWORLD)
                        && MinecraftApi.hasPermission(source, 2))
                .then(Commands.literal("reset").executes(context -> reset(context.getSource())))
                .then(Commands.literal("start").executes(context -> start(context.getSource())))));
    }

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (!isFixture(event.getServer())) return;
        var level = event.getServer().overworld();
        console(level, RESET_BLOCK, RESET, Blocks.RED_CONCRETE, "一键复原");
        console(level, START_BLOCK, START, Blocks.GREEN_CONCRETE, "开始交战");
    }

    @SubscribeEvent
    public static void join(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isFixture(player.level().getServer())
                || !player.getGameProfile().name().equals("CampaignB")) return;
        player.teleportTo(player.level(), 12.5, 80, 27.5, Set.of(), 180, 0, true);
        give(player, ModItems.FIELD_SIGNAL_FLAG.get());
        give(player, ModItems.JOINT_SIGNAL_FLAG.get());
        give(player, ModItems.FORMATION_SIGNAL_FLAG.get());
        player.sendSystemMessage(Component.literal("Truman 前线场 · 红台复原，绿台开战。请在标记处等练习盾队和弓队整备。"));
        var training = TRAINING.computeIfAbsent(player.level().getServer(), server -> new Training(player));
        training.player = player;
        WarServerEvents.existing(player.level().getServer()).flatMap(WarServerRuntime::session).ifPresent(session ->
                Sagadyssey.LOGGER.info("FRONTLINE_WAR_READY units={}", session.units().size()));
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var training = TRAINING.get(event.getServer());
        if (training == null || training.ready || training.player.hasDisconnected() || event.getServer().getTickCount() % 10 != 0) return;
        var player = training.player;
        var core = WarServerEvents.existing(event.getServer()).orElse(null);
        var muster = WarMusterRuntime.existing(event.getServer()).orElse(null);
        if (core == null || muster == null || core.field().isEmpty()) return;
        var actor = CharacterRegistry.currentId(player);
        if (actor == null) return;
        UUID army = WarMusterEntry.armyId(actor, ARMY);
        if (!muster.book().owns(actor, army)) return;
        UUID shields = WarMusterEntry.unitId(army, SHIELDS);
        UUID archers = WarMusterEntry.unitId(army, BOWS);
        if (muster.book().unit(shields).isEmpty()) muster.createUnit(player, ARMY, SHIELDS,
                new WarLoadout(WarLoadout.Mount.FOOT, WarLoadout.Weapon.SWORD, true, false).id());
        if (muster.book().unit(archers).isEmpty()) muster.createUnit(player, ARMY, BOWS,
                new WarLoadout(WarLoadout.Mount.FOOT, WarLoadout.Weapon.BOW, false, false).id());
        if (!muster.book().unit(shields).filter(unit -> unit.recorded() && muster.book().durable(unit)).isPresent()
                || !muster.book().unit(archers).filter(unit -> unit.recorded() && muster.book().durable(unit)).isPresent()) return;
        if (training.shields.isEmpty()) {
            for (int i = 0; i < 3; i++) {
                training.shields.add(spawn(player, actor, new BlockPos(9 + i, 80, 24), true, i + 1));
                training.archers.add(spawn(player, actor, new BlockPos(13 + i, 80, 26), false, i + 1));
            }
        }
        for (var squad : List.of(training.shields, training.archers)) {
            for (var npc : squad) {
                if (training.submitted.contains(npc.getUUID()) || npc.distanceToSqr(player) > 36) continue;
                try {
                    var offer = muster.propose(player, npc, ARMY, squad == training.shields ? SHIELDS : BOWS, 1, 2);
                    if (muster.confirmFrontlineFixture(player, offer.ticket()).accepted()) training.submitted.add(npc.getUUID());
                } catch (IllegalArgumentException unavailable) {
                    if (event.getServer().getTickCount() % 100 == 0) {
                        Sagadyssey.LOGGER.info("FRONTLINE_WAR_MUSTER_WAIT {}", unavailable.getMessage());
                    }
                }
            }
        }
        var field = core.field().orElseThrow();
        var reports = field.reports(actor, army);
        if (reports.stream().filter(row -> row.unit().equals(shields)).count() < 3
                || reports.stream().filter(row -> row.unit().equals(archers)).count() < 3) return;
        if (!SignalFlagControls.preparePracticeVolley(player, shields.toString(), archers.toString(),
                new BlockPos(7, 80, 13), new BlockPos(9, 80, 29), new BlockPos(11, 80, 18),
                new BlockPos(15, 80, 29), new BlockPos(2, 80, 6))) return;
        training.ready = true;
        player.sendSystemMessage(Component.literal("练习盾队和弓队已就绪。金旗已填好举盾还击，也可用同一张军令地图分别调动两队。"));
        Sagadyssey.LOGGER.info("FRONTLINE_WAR_PRACTICE_READY shields=3 archers=3");
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        TRAINING.remove(event.getServer());
    }

    private static NpcBase spawn(ServerPlayer player, UUID actor, BlockPos pos, boolean shield, int number) {
        var level = player.level();
        var npc = new NpcBase(NpcEntityTypes.NPC_BASE.get(), level);
        var name = (shield ? "练习盾兵 " : "练习弓手 ") + number;
        UUID identity = UUID.nameUUIDFromBytes(("sagadyssey/frontline/v1/" + name).getBytes(StandardCharsets.UTF_8));
        npc.setUUID(identity);
        npc.setCharacterId(identity);
        npc.setAppearanceProfile(com.jgeted.sagadyssey.npc.appearance.NpcAppearanceProfile.forIdentity(identity));
        npc.setNpcName(name);
        npc.setCustomName(Component.literal(name));
        npc.setCustomNameVisible(true);
        npc.setProfession(NpcProfession.WORKER);
        npc.setFaction(FactionRegistry.get("sagadyssey:merchant_guild"));
        npc.setCommand(NpcCommand.STAY);
        npc.setPersistenceRequired();
        npc.addTag(FIXTURE_TAG);
        npc.snapTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 180, 0);
        npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(shield ? Items.IRON_SWORD : Items.BOW));
        npc.setItemSlot(EquipmentSlot.OFFHAND, shield ? new ItemStack(Items.SHIELD) : ItemStack.EMPTY);
        npc.getPersonalInventory().clearContent();
        npc.getPersonalInventory().setItem(0, new ItemStack(Items.BREAD, 12));
        if (!shield) {
            npc.getPersonalInventory().setItem(1, new ItemStack(Items.IRON_SWORD));
            npc.getPersonalInventory().setItem(2, new ItemStack(Items.ARROW, 32));
        }
        if (!level.addFreshEntity(npc)) throw new IllegalStateException("practice NPC could not spawn");
        var life = NpcLifeData.get(level.getServer());
        life.ensureRegistered(npc, level.getGameTime());
        life.setHunger(npc.getCharacterId(), 300, level.getGameTime());
        ServiceRelationshipData.get(level.getServer()).beginVoluntaryEmployment(actor, npc.getCharacterId(), level.getGameTime());
        return npc;
    }

    private static int reset(CommandSourceStack source) {
        if (!atConsole(source, RESET_BLOCK, RESET)) return 0;
        try {
            Files.writeString(source.getServer().getWorldPath(LevelResource.ROOT).resolve(MARKER), "reset\n",
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            source.getServer().getPlayerList().broadcastSystemMessage(Component.literal("正在恢复开局，测试窗口将自动重新进入。"), false);
            Sagadyssey.LOGGER.info("FRONTLINE_WAR_RESET_REQUESTED");
            return 1;
        } catch (IOException failure) {
            Sagadyssey.LOGGER.error("无法请求前线测试场复原", failure);
            return 0;
        }
    }

    private static int start(CommandSourceStack source) {
        if (!atConsole(source, START_BLOCK, START)) return 0;
        for (String command : new String[]{
                "saga politics set_relation kingdom church allied",
                "saga politics set_relation kingdom merchant_guild war",
                "saga politics set_relation church merchant_guild war"}) {
            source.getServer().getCommands().performPrefixedCommand(source.getServer().createCommandSourceStack(), command);
        }
        Sagadyssey.LOGGER.info("FRONTLINE_WAR_STARTED");
        return 1;
    }

    private static boolean atConsole(CommandSourceStack source, BlockPos pos, String command) {
        return source.getEntity() == null && BlockPos.containing(source.getPosition()).equals(pos)
                && source.getLevel().getBlockEntity(pos) instanceof CommandBlockEntity block
                && block.getCommandBlock().getCommand().equals(command);
    }

    private static void give(ServerPlayer player, Item item) {
        if (!player.getInventory().contains(stack -> stack.is(item))) player.addItem(new ItemStack(item));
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
}
