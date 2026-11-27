package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.household.HouseholdBereavement;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.TempleRecord;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

final class IntestateDivision {
    private IntestateDivision() {}

    static Review review(TempleRecord temple, UUID deceased, LivingEntity heir, LivingEntity clerk,
                         ServerPlayer guide, boolean accept) {
        var server = heir.level().getServer();
        var data = IntestateEstateData.get(server);
        var estate = division(server, data, deceased, heir, guide);
        long now = server.overworld().getGameTime();
        UUID person = TestamentService.person(heir);
        boolean minor = IntestateGuardianship.check(server, heir, person, guide);
        UUID guideId = guide == null ? null : TestamentService.person(guide);
        if (estate.contains("DivisionTemple") && !id(estate, "DivisionTemple").equals(temple.id()))
            throw new IllegalStateException("请到最初登记分产的教区");
        IntestateEstateService.requireJurisdiction(server, estate, temple);
        TestamentService.requireClerk(server, temple, clerk, now);
        TestamentService.meet(server, temple, heir, clerk);
        if (guide != null) {
            TestamentService.meet(server, temple, guide, heir);
            TestamentService.meet(server, temple, guide, clerk);
            requireReport(server, guideId, deceased, now);
        }
        var report = requireReport(server, person, deceased, now);
        var row = heirRow(estate, person);
        IntestateEstateService.reconcile(server, data, estate);
        boolean reviewRepresentation = (minor || row.getBooleanOr("MinorGuardian", false)) && !estate.contains("Receipt");
        if (row.contains("Report") && !reviewRepresentation) requireSameGuide(row, guideId);
        if (!estate.contains("Receipt")) {
            TestamentService.requireNoOutstandingDebt(server, deceased);
            IntestateEstateService.inventory(server, estate, true);
        }
        var share = shares(estate, server.registryAccess()).get(person).values().stream()
                .<Component>map(stack -> Component.empty().append(stack.getDisplayName()).append(" × " + stack.getCount())).toList();
        if (accept && (!row.contains("Report") || reviewRepresentation)) {
            estate.store("DivisionTemple", UUIDUtil.CODEC, temple.id());
            row.store("Report", UUIDUtil.CODEC, report.id());
            row.store("Clerk", UUIDUtil.CODEC, TestamentService.person(clerk));
            if (guideId != null) row.store("Guide", UUIDUtil.CODEC, guideId);
            if (minor) row.putBoolean("MinorGuardian", true);
            else row.remove("MinorGuardian");
            row.putLong("At", now);
            data.setDirty();
        }
        var store = allConfirmed(estate) ? IntestateEstateService.position(estate) : null;
        return new Review(share, store, estate.read("Receipt", UUIDUtil.CODEC).orElse(null));
    }

    static void withdraw(TempleRecord temple, UUID deceased, ServerPlayer heir, LivingEntity clerk) {
        var server = heir.level().getServer();
        var data = IntestateEstateData.get(server);
        var estate = division(server, data, deceased, heir, null);
        var row = heirRow(estate, TestamentService.person(heir));
        if (!row.contains("Report")) throw new IllegalStateException("本人尚未确认份额");
        if (!id(estate, "DivisionTemple").equals(temple.id())) throw new IllegalStateException("请到最初登记分产的教区");
        IntestateEstateService.requireJurisdiction(server, estate, temple);
        TestamentService.requireClerk(server, temple, clerk, server.overworld().getGameTime());
        TestamentService.meet(server, temple, heir, clerk);
        IntestateEstateService.reconcile(server, data, estate);
        if (estate.contains("Receipt")) throw new IllegalStateException("原物已交付，请持回执核对");
        row.remove("Report");
        row.remove("Clerk");
        row.remove("At");
        if (estate.getListOrEmpty("Heirs").stream().noneMatch(value -> ((CompoundTag) value).contains("Report")))
            estate.remove("DivisionTemple");
        data.setDirty();
    }

    record Review(List<Component> items, BlockPos store, UUID receipt) {}

    static UUID deliver(UUID deceased, LivingEntity heir, ServerPlayer guide) {
        var server = heir.level().getServer();
        var data = IntestateEstateData.get(server);
        var estate = division(server, data, deceased, heir, guide);
        UUID person = TestamentService.person(heir);
        var row = heirRow(estate, person);
        UUID guideId = guide == null ? null : TestamentService.person(guide);
        if (!row.contains("Report")) throw new IllegalStateException("请先在教区确认本人份额");
        requireSameGuide(row, guideId);
        if (!allConfirmed(estate)) throw new IllegalStateException("其他原户亲属尚未全部确认份额");
        IntestateEstateService.reconcile(server, data, estate);
        if (estate.contains("Receipt")) return id(estate, "Receipt");

        var temple = ReligionData.get(server).temple(id(estate, "DivisionTemple"));
        IntestateEstateService.requireJurisdiction(server, estate, temple);
        TestamentService.requireNoOutstandingDebt(server, deceased);
        var original = IntestateEstateService.inventory(server, estate, true);
        if (guide != null) {
            if (guide.level() != original.getLevel() || guide.distanceToSqr(heir) > 16
                    || !guide.hasLineOfSight(heir) || !heir.hasLineOfSight(guide)
                    || !ReligionService.interacting(guide, original.getBlockPos())
                    || !com.jgeted.sagadyssey.social.language.SocialLanguageData.get(server).canConverse(guideId, person))
                throw new IllegalStateException("请陪同原继承人到私仓");
        }
        var recipients = new LinkedHashMap<UUID, LivingEntity>();
        var characters = CharacterRegistryData.get(server);
        var level = (net.minecraft.server.level.ServerLevel) original.getLevel();
        for (UUID relative : IntestateEstateService.heirs(estate)) {
            var signed = heirRow(estate, relative);
            LivingEntity body;
            if (relative.equals(person)) {
                body = heir;
            } else if (signed.contains("Guide")) {
                body = characters.findLoadedNpc(server, relative);
            } else {
                UUID account = characters.accountForCharacter(relative);
                body = account == null ? null : level.getPlayerByUUID(account);
            }
            if (body == null || body.level() != level || !ReligionService.interacting(body, original.getBlockPos())
                    || !TestamentService.person(body).equals(relative))
                throw new IllegalStateException("所有原继承人须到同一私仓领取");
            IntestateEstateService.eligible(server, data, deceased, body);
            IntestateGuardianship.requireAtStore(level, original.getBlockPos(), body, relative, signed);
            recipients.put(relative, body);
        }

        var rights = RightsStateData.get(server);
        var source = IntestateEstateService.source(estate);
        var endpoints = new LinkedHashMap<UUID, TransferEndpoint>();
        var revisions = new ArrayList<ExpectedRevision>();
        endpoints.put(source, new TransferEndpoint(source, original));
        revisions.add(new ExpectedRevision(source, rights.context(source).revision()));
        var shares = shares(estate, server.registryAccess());
        for (var recipient : recipients.entrySet()) {
            if (shares.get(recipient.getKey()).isEmpty()) continue;
            var body = recipient.getValue();
            var destination = TestamentService.bag(rights, body, recipient.getKey());
            endpoints.put(destination.containerId(), new TransferEndpoint(destination.containerId(), ReligionService.inventory(body)));
            revisions.add(new ExpectedRevision(destination.containerId(), destination.revision()));
        }
        long now = server.overworld().getGameTime();
        var request = new TransferRequest(UUID.randomUUID(), SubjectRef.character(IntestateGuardianship.initiator(row, person)), TransferIntent.GIFT,
                legs(estate, shares), revisions, IntestateEstateService.token(deceased), now,
                Map.of(source, SubjectRef.character(deceased)));
        UUID receipt = IntestateEstateService.submit(server, data, estate, request, endpoints, now);
        recipients.keySet().forEach(relative -> IntestateEstateService.finishVisit(server, relative));
        return receipt;
    }

    static boolean ready(CompoundTag estate, UUID temple, UUID person, UUID guide, boolean minor) {
        if (!estate.contains("Heirs") || !estate.contains("DivisionTemple")) return false;
        if (!id(estate, "DivisionTemple").equals(temple)) throw new IllegalStateException("请到最初登记分产的教区");
        if (!allConfirmed(estate)) return false;
        var row = heirRow(estate, person);
        if (IntestateGuardianship.representationMatches(row, guide, minor)) return true;
        if (!minor && !row.getBooleanOr("MinorGuardian", false)) requireSameGuide(row, guide);
        return false;
    }

    private static CompoundTag division(MinecraftServer server, IntestateEstateData data, UUID deceased,
                                        LivingEntity heir, ServerPlayer guide) {
        var estate = IntestateEstateService.eligible(server, data, deceased, heir);
        if (!estate.contains("Heirs")) throw new IllegalStateException("此遗产请走单人核验与领取");
        if (guide == null ? !(heir instanceof ServerPlayer) : !(heir instanceof NpcBase))
            throw new IllegalStateException("请由玩家继承人本人办理，或陪同原继承人 NPC");
        return estate;
    }

    private static com.jgeted.sagadyssey.knowledge.BeliefRecord requireReport(MinecraftServer server, UUID person,
                                                                             UUID deceased, long now) {
        var report = HouseholdBereavement.report(server, person, deceased, now);
        if (report == null) throw new IllegalStateException("请先取得能核对的死讯");
        return report;
    }

    private static CompoundTag heirRow(CompoundTag estate, UUID person) {
        for (var value : estate.getListOrEmpty("Heirs")) {
            var row = (CompoundTag) value;
            if (id(row, "Person").equals(person)) return row;
        }
        throw new IllegalStateException("不在死亡时登记的原亲属名单内");
    }

    private static boolean allConfirmed(CompoundTag estate) {
        return estate.getListOrEmpty("Heirs").stream().allMatch(row -> ((CompoundTag) row).contains("Report"));
    }

    private static void requireSameGuide(CompoundTag row, UUID guide) {
        if (!Objects.equals(guide, row.read("Guide", UUIDUtil.CODEC).orElse(null)))
            throw new IllegalStateException("请由核验时登记的原陪同人办理");
    }

    private static UUID destination(CompoundTag estate, UUID person) {
        return heirRow(estate, person).contains("Guide") ? ContainerIds.npcPersonal(person) : ContainerIds.playerPersonal(person);
    }

    private static Map<UUID, Map<ItemFingerprint, ItemStack>> shares(CompoundTag estate, HolderLookup.Provider registries) {
        var people = IntestateEstateService.heirs(estate);
        var lots = new LinkedHashMap<ItemFingerprint, ItemStack>();
        for (var stack : IntestateEstateService.stockItems(estate, registries)) {
            var lot = lots.putIfAbsent(ItemFingerprint.of(stack), stack.copy());
            if (lot == null) continue;
            if (!ItemStack.isSameItemSameComponents(lot, stack))
                throw new IllegalStateException("不同原物需要单独辨认，分产等待核对");
            lot.grow(stack.getCount());
        }
        var result = new LinkedHashMap<UUID, Map<ItemFingerprint, ItemStack>>();
        people.forEach(person -> result.put(person, new LinkedHashMap<>()));
        int offset = 0;
        for (var lot : lots.entrySet()) {
            int each = lot.getValue().getCount() / people.size();
            int remaining = lot.getValue().getCount() % people.size();
            for (int i = 0; i < people.size(); i++) {
                int quantity = each + (i < remaining ? 1 : 0);
                if (quantity > 0)
                    result.get(people.get((offset + i) % people.size())).put(lot.getKey(), lot.getValue().copyWithCount(quantity));
            }
            offset = (offset + remaining) % people.size();
        }
        return result;
    }

    private static List<TransferLeg> legs(CompoundTag estate, Map<UUID, Map<ItemFingerprint, ItemStack>> shares) {
        var source = IntestateEstateService.source(estate);
        var legs = new ArrayList<TransferLeg>();
        shares.forEach((person, items) -> items.forEach((fingerprint, stack) ->
                legs.add(new TransferLeg(source, destination(estate, person), fingerprint, stack.getCount()))));
        return legs;
    }

    static TransferRequest pendingRequest(CompoundTag estate, HolderLookup.Provider registries) {
        var request = TransferRequest.fromIdentity(id(estate, "PendingId"), estate.getCompoundOrEmpty("Pending"), 0);
        var deceased = id(estate, "Deceased");
        var source = IntestateEstateService.source(estate);
        var legs = legs(estate, shares(estate, registries));
        var containers = new HashSet<UUID>();
        containers.add(source);
        legs.forEach(leg -> containers.add(leg.destinationContainerId()));
        if (!allConfirmed(estate) || request.intent() != TransferIntent.GIFT
                || !IntestateEstateService.heirs(estate).stream()
                .map(heir -> SubjectRef.character(IntestateGuardianship.initiator(heirRow(estate, heir), heir)))
                .anyMatch(request.initiatedBy()::equals)
                || !request.authority().equals(IntestateEstateService.token(deceased))
                || !request.sourceAuthorities().equals(Map.of(source, SubjectRef.character(deceased)))
                || !request.legs().equals(legs) || request.expectedRevisions().size() != containers.size()
                || request.expectedRevisions().stream().anyMatch(revision -> !containers.remove(revision.containerId()))
                || !request.expectedRevisions().contains(new ExpectedRevision(source, estate.getLongOr("StockRevision", -1))))
            throw new IllegalArgumentException("invalid intestacy division transfer");
        return request;
    }

    static void validate(CompoundTag estate, HolderLookup.Provider registries) {
        var people = IntestateEstateService.heirs(estate);
        if (people.size() < 2 || new HashSet<>(people).size() != people.size()
                || estate.contains("Heir") || estate.contains("Temple"))
            throw new IllegalArgumentException("invalid joint intestacy heirs");
        boolean confirmed = false;
        for (Tag value : estate.getListOrEmpty("Heirs")) {
            var row = (CompoundTag) value;
            if (row.contains("Report")) {
                confirmed = true;
                id(row, "Report");
                id(row, "Clerk");
                IntestateGuardianship.validate(row, id(row, "Person"));
                if (row.getLongOr("At", -1) < estate.getLongOr("Death", 0)
                        || row.contains("Guide") && id(row, "Person").equals(id(row, "Guide")))
                    throw new IllegalArgumentException("invalid intestacy division confirmation");
            } else if (row.contains("Guide") || row.contains("Clerk") || row.contains("At") || row.contains("MinorGuardian")) {
                throw new IllegalArgumentException("partial intestacy division confirmation");
            }
        }
        if (confirmed != estate.contains("DivisionTemple")) throw new IllegalArgumentException("missing division parish");
        if (confirmed) id(estate, "DivisionTemple");
        if (estate.contains("PendingId")) pendingRequest(estate, registries);
        if (estate.contains("Receipt")) {
            id(estate, "Receipt");
            if (!allConfirmed(estate) || estate.contains("PendingId")) throw new IllegalArgumentException("invalid division receipt");
        }
    }
}
