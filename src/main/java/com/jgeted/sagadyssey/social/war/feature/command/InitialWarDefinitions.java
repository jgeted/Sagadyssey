package com.jgeted.sagadyssey.social.war.feature.command;

import com.jgeted.sagadyssey.social.war.api.WarKey;
import com.jgeted.sagadyssey.social.war.api.WarIntent;
import com.jgeted.sagadyssey.social.war.domain.WarDefinitions;
import com.jgeted.sagadyssey.social.war.domain.WarLoadoutCatalog;

import java.util.List;
import java.util.Set;

/** 初始稳定定义ID，不包含尚未接入的世界战斗或免费的共享能力。 */
public final class InitialWarDefinitions {
    public static final WarKey CORE = key("core");
    public static final WarKey MOVE = key("order/move");
    public static final WarKey HOLD = key("order/hold");
    public static final WarKey RETREAT = key("order/retreat");
    public static final WarKey RALLY = key("order/rally");
    public static final WarKey CHARGE = key("order/charge");
    public static final WarKey ADVANCE = key("order/advance");
    public static final WarKey HIDE = key("order/hide");
    public static final WarKey FOLLOW = key("order/follow");
    public static final WarKey COVER = key("order/cover");
    public static final WarKey SHIELD = key("order/shield");
    public static final WarKey RETURN_FIRE = key("order/return_fire");
    public static final WarKey FILE = WarIntent.SINGLE_FILE;
    public static final Set<WarKey> LOCAL_ORDERS = Set.of(ADVANCE, HIDE, FOLLOW, COVER, SHIELD, RETURN_FIRE, FILE);
    public static final List<WarKey> MAP_ORDERS = List.of(MOVE, HOLD, RETREAT, RALLY, CHARGE);
    public static final WarLoadoutCatalog LOADOUTS = WarLoadoutCatalog.initial();
    public static final List<WarKey> TROOPS = List.copyOf(LOADOUTS.profiles().keySet());
    public static final List<WarKey> LEGACY_TROOPS = List.copyOf(LOADOUTS.legacyAliases().keySet());

    private InitialWarDefinitions() {}
    private static WarKey key(String path) { return new WarKey("sagadyssey", "war/" + path); }

    public static String orderLabel(WarKey kind) {
        if (!"sagadyssey".equals(kind.namespace())) return kind.toString();
        return switch (kind.path()) {
            case "war/order/move" -> "行军";
            case "war/order/hold" -> "坚守";
            case "war/order/retreat" -> "撤退";
            case "war/order/rally" -> "集结";
            case "war/order/charge" -> "突击";
            case "war/order/advance" -> "交战推进";
            case "war/order/hide" -> "潜伏";
            case "war/order/follow" -> "跟随";
            case "war/order/cover" -> "留守掩护";
            case "war/order/shield" -> "举盾";
            case "war/order/return_fire" -> "阵位还击";
            case "war/order/file" -> "纵队通过";
            default -> kind.toString();
        };
    }

    public static WarDefinitions create() {
        var builder = new WarDefinitions.Builder();
        builder.register(new WarDefinitions.Definition(CORE, WarDefinitions.Kind.MODULE, 1, Set.of()));
        for (WarKey troop : TROOPS) {
            builder.register(new WarDefinitions.Definition(troop, WarDefinitions.Kind.TROOP, 1, Set.of(CORE)));
        }
        for (WarKey legacy : LEGACY_TROOPS) {
            builder.register(new WarDefinitions.Definition(legacy, WarDefinitions.Kind.TROOP, 1, Set.of(CORE)));
        }
        for (WarKey order : java.util.stream.Stream.concat(MAP_ORDERS.stream(), LOCAL_ORDERS.stream()).sorted().toList()) {
            builder.register(new WarDefinitions.Definition(order, WarDefinitions.Kind.ORDER, 1, Set.of(CORE)));
        }
        return builder.freeze();
    }
}
