package com.jgeted.sagadyssey.npc.command.flag;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.npc.command.CommandGroupAttachments;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class SignalFlagControls {
    private SignalFlagControls() {}

    @SubscribeEvent
    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("flag")
                .requires(source -> source.getEntity() instanceof ServerPlayer p && held(p) != null)
                .executes(context -> control(context.getSource(), "open", ""))
                .then(Commands.literal("control")
                        .then(Commands.argument("action", StringArgumentType.word())
                                .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "action"), ""))
                                .then(Commands.argument("value", StringArgumentType.word())
                                        .executes(c -> control(c.getSource(), StringArgumentType.getString(c, "action"),
                                                StringArgumentType.getString(c, "value"))))))));
    }

    private static SignalFlagItem held(ServerPlayer player) {
        return player.getMainHandItem().getItem() instanceof SignalFlagItem item ? item : null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void chooseNpc(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getTarget() instanceof NpcBase npc)
                || !(event.getItemStack().getItem() instanceof SignalFlagItem flag)) return;
        if (event.getEntity() instanceof ServerPlayer player) {
            try {
                var signals = SquadSignals.get(player.level().getServer());
                var session = signals.access(player);
                if (flag.formation()) {
                    if (session.war == null) throw SquadSignals.problem("需要在役兵团才能重新编队");
                    selectFormation(session, session.war.unitOf(npc));
                } else signals.select(session, npc, flag.joint());
            } catch (IllegalArgumentException ex) {
                SquadSignals.fail(player, ex);
            }
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        SquadSignals.tick(event.getServer());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void wearNpcShield(LivingShieldBlockEvent event) {
        if (!(event.getEntity() instanceof NpcBase npc) || !(npc.level() instanceof ServerLevel level)
                || !event.getBlocked() || event.getBlockedDamage() <= 0) return;
        var order = SquadSignals.current(npc);
        var hand = npc.getUsedItemHand();
        var shield = npc.getItemBlockingWith();
        if (shield == null) return;
        boolean raised = order != null && order.shieldHand(npc) == hand
                || MilitaryFlagControl.shieldRaised(npc);
        if (!raised) return;
        var blocking = shield.get(DataComponents.BLOCKS_ATTACKS);
        if (blocking == null) return;
        // Vanilla charges shielding durability to players only.
        int wear = event.shieldDamage() >= 0 ? event.shieldDamage() : blocking.itemDamage().apply(event.getBlockedDamage());
        if (wear > 0) shield.hurtAndBreak(wear, level, npc, item -> npc.onEquippedItemBroken(item, hand.asEquipmentSlot()));
    }

    public static boolean preparePracticeVolley(ServerPlayer player, String shields, String archers,
                                                 BlockPos shieldPost, BlockPos shieldWithdrawal,
                                                 BlockPos bowPost, BlockPos bowWithdrawal, BlockPos threat) {
        var signals = SquadSignals.get(player.level().getServer());
        var session = signals.access(player);
        if (session.war == null) return false;
        if (!session.drafts.isEmpty()) return true;
        session.tactic = SignalTactic.VOLLEY;
        session.single = shields;
        signals.select(session, shields, true);
        signals.select(session, archers, true);
        session.drafts.get(shields).goal = shieldPost;
        session.drafts.get(shields).ready = shieldWithdrawal;
        session.drafts.get(archers).goal = bowPost;
        session.drafts.get(archers).ready = bowWithdrawal;
        session.objective = threat;
        return true;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SquadSignals.logout(player);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        SquadSignals.stop(event.getServer());
    }

    private static int control(CommandSourceStack source, String action, String value) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 0;
        SignalFlagItem flag = held(player);
        if (flag == null) return 0;
        var signals = SquadSignals.get(player.level().getServer());
        try {
            var session = signals.access(player);
            if (flag.formation()) return formationControl(signals, session, action, value);
            boolean joint = flag.joint();
            switch (action) {
                case "open" -> { }
                case "pick" -> signals.select(session, value, joint);
                case "stance" -> {
                    var order = choice(SignalTactic.Action.class, value);
                    if (!order.basic()) throw SquadSignals.problem("该动作由金旗合令安排");
                    if (!joint) {
                        session.action = order;
                    } else {
                        SquadSignals.requireEditable(session);
                        var row = session.drafts.get(session.editing);
                        if (row == null || order == SignalTactic.Action.FOLLOW) throw SquadSignals.problem("请先选队和有限动作");
                        row.action = order;
                    }
                }
                case "follow" -> {
                    if (joint || session.action != SignalTactic.Action.FOLLOW) throw SquadSignals.problem("请先选白旗跟随");
                    signals.single(session, null);
                    return 1;
                }
                default -> {
                    if (!joint) throw SquadSignals.problem("请手持金色合令旗");
                    if (jointControl(signals, session, action, value)) return 1;
                }
            }
            open(signals, session, joint);
            return 1;
        } catch (IllegalArgumentException ex) {
            SquadSignals.fail(player, ex);
            return 0;
        }
    }

    private static int formationControl(SquadSignals signals, SquadSignals.Session session, String action, String value) {
        switch (action) {
            case "open" -> { }
            case "formpick" -> selectFormation(session, value);
            case "formclear" -> { session.formTarget = null; session.formSource = null; }
            case "formmerge" -> {
                if (session.war == null || session.formTarget == null || session.formSource == null) {
                    throw SquadSignals.problem("请先选择接收队和并入队");
                }
                String target = session.formTarget;
                String source = session.formSource;
                int moved = session.war.merge(target, source);
                signals.detach(session, target, "编制已变更");
                signals.detach(session, source, "在役战斗成员已并队");
                session.single = target;
                session.drafts.remove(source);
                session.formSource = null;
                SquadSignals.tell(session.player, session.war.name(source) + "的 " + moved
                        + " 名在役战斗成员已并入" + session.war.name(target) + "。用白旗或军令地图给合编队下令。");
            }
            default -> throw SquadSignals.problem("未知编队操作");
        }
        openFormation(session);
        return 1;
    }

    private static void selectFormation(SquadSignals.Session session, String id) {
        if (session.war == null || session.war.units().stream().noneMatch(unit -> unit.id().equals(id))) {
            throw SquadSignals.problem("请选择有权指挥的在役兵团");
        }
        if (id.equals(session.formTarget)) {
            session.formTarget = session.formSource;
            session.formSource = null;
        } else if (id.equals(session.formSource)) session.formSource = null;
        else if (session.formTarget == null) session.formTarget = id;
        else session.formSource = id;
        SquadSignals.tell(session.player, "接收队：" + session.war.name(session.formTarget)
                + " · 并入队：" + session.war.name(session.formSource));
    }

    static void openFormation(SquadSignals.Session session) {
        List<DialogBody> body = new ArrayList<>();
        List<ActionButton> actions = new ArrayList<>();
        if (session.war == null) body.add(line("没有可编组的在役兵团。"));
        else {
            body.add(line("先选接收队，再选并入队。可右键队员选择。"));
            body.add(line("接收队：" + session.war.name(session.formTarget) + " · 并入队：" + session.war.name(session.formSource)));
            for (var unit : session.war.units()) {
                String role = unit.id().equals(session.formTarget) ? "接收 · " : unit.id().equals(session.formSource) ? "并入 · " : "";
                actions.add(button(role + unit.name() + " · " + unit.count() + " 人", "formpick", unit.id()));
            }
            if (session.formTarget != null && session.formSource != null) actions.add(button("确认合并两队", "formmerge", ""));
            if (session.formTarget != null) actions.add(button("清除选择", "formclear", ""));
        }
        show(session, "绿旗 · 编队", body, actions);
    }

    private static boolean jointControl(SquadSignals signals, SquadSignals.Session session,
                                        String action, String value) {
        switch (action) {
            case "tactic" -> {
                SquadSignals.requireEditable(session);
                session.tactic = choice(SignalTactic.class, value);
                session.marking = null;
            }
            case "edit" -> {
                SquadSignals.requireEditable(session);
                if (!session.drafts.containsKey(value)) throw SquadSignals.problem("这支队伍不在草稿里");
                session.editing = value;
                session.marking = null;
            }
            case "point" -> {
                SquadSignals.requireEditable(session);
                var marker = choice(SquadSignals.Mark.class, value);
                if ((marker == SquadSignals.Mark.READY || marker == SquadSignals.Mark.GOAL)
                        && !session.drafts.containsKey(session.editing)) {
                    throw SquadSignals.problem("先选择要设置的小队");
                }
                session.marking = marker;
                SquadSignals.tell(session.player, "请用金旗右键要记录的地面上表面");
                return true;
            }
            case "publish" -> {
                signals.publish(session);
                return true;
            }
            case "skip" -> {
                if (session.run == null || !session.run.paused || session.run.finished) {
                    throw SquadSignals.problem("只能从暂停的合令中解除一队的后续步骤");
                }
                signals.detach(session, value, "已手动解除本轮后续步骤");
            }
            case "resume" -> signals.resume(session);
            case "end" -> signals.end(session);
            case "clear" -> {
                SquadSignals.requireEditable(session);
                session.drafts.clear();
                session.editing = null;
                session.marking = null;
                session.gate = null;
                session.objective = null;
                session.run = null;
            }
            default -> throw SquadSignals.problem("未知旗令操作");
        }
        return false;
    }

    private static <E extends Enum<E>> E choice(Class<E> type, String value) {
        try { return Enum.valueOf(type, value); }
        catch (IllegalArgumentException ex) { throw SquadSignals.problem("选项无效，请重新打开旗令面板"); }
    }

    static void open(SquadSignals signals, SquadSignals.Session session, boolean joint) {
        var group = CommandGroupAttachments.get(session.player);
        List<DialogBody> body = new ArrayList<>();
        List<ActionButton> actions = new ArrayList<>();
        if (joint) {
            body.add(line("「" + session.tactic.label + "」 " + session.tactic.description));
            body.add(line(signals.status(session)));
        } else {
            body.add(line("收令：" + SquadSignals.name(session, session.single) + " · " + session.action.label));
            if (session.war != null) body.add(line(session.war.status(session.single)));
            body.add(line("持旗右键队员可换队。选好动作，关闭面板后右键地面。"));
            if (session.action == SignalTactic.Action.ADVANCE && session.war == null) {
                body.add(line("到目标附近按原有权限作战。普通雇佣只允许防御，主动交战需要已有危险职责授权。"));
            }
        }
        if (joint && session.run != null && session.run.running()) {
            if (session.run.paused) {
                actions.add(button(session.run.tactic == SignalTactic.CAPTURE ? "重新检查夺点条件" : "确认继续其余队",
                        "resume", ""));
                for (var squad : session.run.squads) {
                    if (!session.run.detached.contains(squad)) {
                        actions.add(button("解除后续 · " + SquadSignals.name(session, squad), "skip", squad));
                    }
                }
            }
            actions.add(button("查看进度", "open", ""));
            actions.add(button("结束合令", "end", ""));
        } else {
            if (joint) jointDraft(session, body, actions);
            else {
                for (var action : SignalTactic.Action.values()) {
                    if (action.basic()) actions.add(button((session.action == action ? "✓ " : "")
                            + action.label, "stance", action.name()));
                }
                if (session.action == SignalTactic.Action.FOLLOW) actions.add(button("挥旗跟随", "follow", ""));
            }
            if (session.war != null) {
                for (var unit : session.war.units()) addSquadButton(session, joint, actions, unit.id(), unit.name(), unit.count());
            } else for (var id : group.squadIds()) {
                if (group.memberCount(id) > 0) addSquadButton(session, joint, actions, id, group.squadName(id), group.memberCount(id));
            }
        }
        show(session, joint ? "金旗 · 合令" : "白旗 · 通令", body, actions);
    }

    private static void addSquadButton(SquadSignals.Session session, boolean joint, List<ActionButton> actions,
                                       String id, String name, long count) {
        boolean chosen = joint ? session.drafts.containsKey(id) : id.equals(session.single);
        actions.add(button((chosen ? "✓ " : "") + name + " · " + count + "人", "pick", id));
    }

    private static void show(SquadSignals.Session session, String title, List<DialogBody> body, List<ActionButton> actions) {
        var common = new CommonDialogData(Component.literal(title),
                Optional.empty(), true, false, DialogAction.CLOSE, body, List.of());
        var close = new ActionButton(new CommonButtonData(Component.literal("回到战场"), Optional.empty(), 148),
                Optional.empty());
        session.player.openDialog(Holder.direct(new MultiActionDialog(common, actions, Optional.of(close), 2)));
    }

    private static void jointDraft(SquadSignals.Session session, List<DialogBody> body, List<ActionButton> actions) {
        body.add(line("按选队顺序分工。同维度 32 格内的在编队员参与，每队至少一人能看见旗。右键空气回到本面板。"));
        for (var tactic : SignalTactic.values()) {
            actions.add(button((session.tactic == tactic ? "✓ " : "") + tactic.label, "tactic", tactic.name()));
        }
        if (!session.drafts.isEmpty()) {
            int i = 0;
            for (var row : session.drafts.entrySet()) {
                var assignment = row.getValue();
                String task = switch (session.tactic) {
                    case CAPTURE -> "准备 " + text(assignment.ready) + " · 守位 " + text(assignment.goal);
                    case VOLLEY -> (i == 0 ? "盾队" : "弓队") + " · 阵位 " + text(assignment.goal)
                            + " · 撤回 " + text(assignment.ready);
                    case LEAPFROG -> "准备 " + text(assignment.ready) + " · 前移 " + text(assignment.goal);
                    case FALLBACK -> i == 0 ? "殿后点 " + text(assignment.ready) + " · 撤回 " + text(assignment.goal)
                            : "撤回 " + text(assignment.goal);
                    case RESERVE -> i < 2 ? "守点 " + text(assignment.goal) : "预备驻地 " + text(assignment.ready);
                    case RELIEF -> i == 0 ? "原守点 " + text(assignment.ready) + " · 撤回点 " + text(assignment.goal)
                            : "交接点 " + text(assignment.goal);
                    case GUARD_ADVANCE -> i == 0 ? "守点 " + text(assignment.goal) : draftRoute(assignment);
                    default -> draftRoute(assignment);
                };
                body.add(line(++i + ". " + SquadSignals.name(session, row.getKey()) + " · " + task));
                actions.add(button("设置 · " + SquadSignals.name(session, row.getKey()), "edit", row.getKey()));
            }
        }
        var row = session.drafts.get(session.editing);
        if (row != null) {
            boolean capture = session.tactic == SignalTactic.CAPTURE;
            body.add(line("正在设置 " + SquadSignals.name(session, session.editing)
                    + (capture ? "。准备点和守位放在共用目标的同侧。" : "。")));
            boolean first = session.editing.equals(session.drafts.sequencedKeySet().getFirst());
            if (session.tactic != SignalTactic.FALLBACK || first) {
                String readyLabel = session.tactic == SignalTactic.VOLLEY ? "记录本队撤回点"
                        : session.tactic == SignalTactic.FALLBACK ? "记录殿后点" : "记录准备点";
                actions.add(button(readyLabel, "point", "READY"));
            }
            String goalLabel = switch (session.tactic) {
                case FALLBACK -> "记录本队撤回点";
                case VOLLEY, CAPTURE -> "记录本队守位";
                case LEAPFROG -> "记录前移落脚点";
                default -> "记录目标点";
            };
            actions.add(button(goalLabel, "point", "GOAL"));
            if (session.tactic == SignalTactic.CONVERGE || session.tactic == SignalTactic.GATE_QUEUE
                    || session.tactic == SignalTactic.GUARD_ADVANCE && !first) {
                for (var action : SignalTactic.Action.values()) {
                    if (action.basic() && action != SignalTactic.Action.FOLLOW) actions.add(button((row.action == action ? "✓ " : "")
                            + action.label, "stance", action.name()));
                }
            }
        }
        if (session.tactic == SignalTactic.CAPTURE) {
            body.add(line("共用目标 " + text(session.objective) + "。将两队守位放在这个点的两侧，距离 2～6 格。"));
            actions.add(button("记录共用目标", "point", "OBJECTIVE"));
        }
        if (session.tactic == SignalTactic.VOLLEY) {
            body.add(line("来箭方向 " + text(session.objective) + "。第一队手持盾，第二队手持弓或弩并带箭。"));
            actions.add(button("记录来箭方向", "point", "OBJECTIVE"));
        }
        if (session.tactic == SignalTactic.GATE_QUEUE) {
            body.add(line("共用门口：" + text(session.gate)));
            actions.add(button("记录共用门口", "point", "GATE"));
        }
        actions.add(button("举金旗发布", "publish", ""));
        actions.add(button("清空草稿", "clear", ""));
    }

    private static String draftRoute(SquadSignals.Assignment assignment) {
        return "准备 " + text(assignment.ready) + " · 目标 " + text(assignment.goal) + " · " + assignment.action.label;
    }

    private static String text(BlockPos pos) { return pos == null ? "未设" : pos.toShortString(); }

    private static PlainMessage line(String value) { return new PlainMessage(Component.literal(value), 302); }

    private static ActionButton button(String label, String action, String value) {
        String command = "/saga flag control " + action + (value.isEmpty() ? "" : " " + value);
        return new ActionButton(new CommonButtonData(Component.literal(label), Optional.empty(), 148),
                Optional.of(new StaticAction(new ClickEvent.RunCommand(command))));
    }
}
