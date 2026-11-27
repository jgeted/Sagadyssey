package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.npc.brain.life.LifeActivityData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.life.NpcFoodItems;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.logistics.WarehouseContainers;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ConsumptionService;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.server.level.ServerLevel;

/** A visit at home can become a shared meal if both diners and the household's food are present. */
public final class HouseholdMealService {
    private HouseholdMealService() {}

    public static boolean afterVisit(ServerLevel level, NpcBase a, NpcBase b, long now) {
        if (a == b || !com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.get()) return false;
        long daytime = Math.floorMod(level.getDayTime(), 24_000);
        if (daytime < 9_000 || daytime >= 12_000 || a.level() != level || b.level() != level
                || !a.isAlive() || !b.isAlive() || a.isSleeping() || b.isSleeping() || a.distanceToSqr(b) > 16
                || !a.hasLineOfSight(b) || !b.hasLineOfSight(a)) return false;
        var server = level.getServer();
        var home = HouseholdData.get(server).forMember(a.getCharacterId());
        if (home == null || !home.contains(b.getCharacterId()) || home.sharedStorage() == null) return false;
        var pantry = home.sharedStorage();
        if (!home.dimension().equals(level.dimension().identifier().toString())
                || !level.hasChunkAt(pantry) || a.blockPosition().distSqr(pantry) > 25
                || b.blockPosition().distSqr(pantry) > 25
                || NaturalVillageEconomyData.protects(server, home.dimension(), pantry)) return false;
        var life = NpcLifeData.get(server);
        var needsA = life.needs(a.getCharacterId());
        var needsB = life.needs(b.getCharacterId());
        if (needsA == null || needsB == null || needsA.hunger() < 150 || needsB.hunger() < 150) return false;
        var stock = WarehouseContainers.asContainer(level.getBlockEntity(pantry));
        if (stock == null) return false;
        String key = "family-meal:" + home.id() + ":" + Math.floorDiv(now, 24_000);
        var receipts = LifeActivityData.get(server);
        if (receipts.settlement(key) != null) return false;
        var rights = RightsStateData.get(server);
        var id = ContainerIds.block("household_storage", home.dimension(), pantry);
        var owner = SubjectRef.household(home.id());
        rights.ensureContext(id, "household:" + home.id() + ":storage", owner, owner, AccessPolicy.HOUSEHOLD);
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            var ration = stock.getItem(slot).copy();
            if (!NpcFoodItems.canConsumePlanned(ration, false) || ration.getCount() < 2) continue;
            receipts.pending(key);
            var result = new ConsumptionService(rights).consume(id, stock, owner, ItemFingerprint.of(ration), 2, key, now);
            if (!result.successful()) {
                receipts.abort(key);
                continue;
            }
            life.feed(a.getCharacterId(), NpcFoodItems.hungerRestore(ration), "家庭同桌用餐", now);
            life.feed(b.getCharacterId(), NpcFoodItems.hungerRestore(ration), "家庭同桌用餐", now);
            life.remember(a.getCharacterId(), new NpcMemoryRecord("family_meal", b.getCharacterId(),
                    "一起吃了家中储备的口粮", 5, 25, now, now + 48_000), now);
            life.remember(b.getCharacterId(), new NpcMemoryRecord("family_meal", a.getCharacterId(),
                    "一起吃了家中储备的口粮", 5, 25, now, now + 48_000), now);
            receipts.done(key);
            return true;
        }
        return false;
    }
}
