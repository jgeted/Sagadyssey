package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.household.HouseholdBereavement;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.ResidentWorkMigrationData;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.TempleRecord;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import com.jgeted.sagadyssey.worldsim.lod.NaturalVillageEconomyData;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ContainerContext;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.HashSet;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

/** Register and distribute the sealed private stock of a deceased NPC household head. */
public final class IntestateEstateService {
    private static final String SEAL = "SagadysseyIntestateEstate";
    private static final Map<MinecraftServer, Map<UUID, Visit>> VISITS =
            java.util.Collections.synchronizedMap(new WeakHashMap<>());

    private IntestateEstateService() {}

    public static void recordDeath(ServerLevel level, UUID deceased, long now) {
        var server = level.getServer();
        var characters = CharacterRegistryData.get(server);
        var death = characters.byId(deceased);
        var life = NpcLifeData.get(server).record(deceased);
        if (death == null || death.alive() || death.deathGameTime() != now || life == null
                || !life.dimension().equals(level.dimension().identifier().toString())
                || life.privateStoragePosition() == null) return;
        var households = HouseholdData.get(server);
        var home = households.forMember(deceased);
        if (home == null || home.settlementId() == null || !home.headCharacterId().equals(deceased)) return;
        var relatives = new ArrayList<>(home.members().stream().filter(member -> member.role().family() && !member.placedForWork()
                        && !ResidentWorkMigrationData.recordedWorkPlacement(server, home.id(), member))
                .map(member -> member.characterId())
                .filter(person -> characters.byId(person) != null && characters.byId(person).alive()).toList());
        var departed = households.departedKin(home, now).stream()
                .filter(person -> characters.byId(person) != null && characters.byId(person).alive()).toList();
        relatives.addAll(departed);
        if (relatives.isEmpty() || TestamentData.get(server).hasOpenDeed(deceased)) return;

        var position = life.privateStoragePosition();
        var dimension = life.dimension();
        var source = ContainerIds.block("private_storage", dimension, position);
        var stock = privateStock(level, position);
        var rights = RightsStateData.get(server);
        var context = rights.context(source);
        if (stock == null || !ownedBy(context, deceased) || stock.isEmpty()
                || stock.getPersistentData().contains(SEAL)) return;

        var estate = new CompoundTag();
        estate.store("Deceased", UUIDUtil.CODEC, deceased);
        if (relatives.size() == 1) {
            estate.store("Heir", UUIDUtil.CODEC, relatives.getFirst());
        } else {
            var heirs = new ListTag();
            for (var relative : relatives) {
                var row = new CompoundTag();
                row.store("Person", UUIDUtil.CODEC, relative);
                heirs.add(row);
            }
            estate.put("Heirs", heirs);
        }
        estate.store("Household", UUIDUtil.CODEC, home.id());
        if (!departed.isEmpty()) {
            var rows = new ListTag();
            for (UUID person : departed) {
                var row = new CompoundTag();
                row.store("Person", UUIDUtil.CODEC, person);
                rows.add(row);
            }
            estate.put("DepartedKin", rows);
        }
        estate.store("Settlement", UUIDUtil.CODEC, home.settlementId());
        estate.putString("Dimension", dimension);
        estate.putLong("Position", position.asLong());
        estate.putLong("Death", now);
        estate.putLong("StockRevision", context.revision());
        estate.put("Items", NaturalVillageEconomyData.items(stock, server.registryAccess()));
        var data = IntestateEstateData.get(server);
        if (data.capture(deceased, estate)) {
            stock.getPersistentData().store(SEAL, UUIDUtil.CODEC, deceased);
            stock.setChanged();
            for (var player : level.players()) {
                if (player.containerMenu != player.inventoryMenu && player.containerMenu.slots.stream().anyMatch(slot ->
                        slot.container == stock || slot.container instanceof CompoundContainer combined && combined.contains(stock)))
                    player.closeContainer();
            }
        }
    }

    public static boolean locked(BlockEntity block) {
        if (block == null || !block.getPersistentData().contains(SEAL) || !(block.getLevel() instanceof ServerLevel level))
            return false;
        var deceased = block.getPersistentData().read(SEAL, UUIDUtil.CODEC).orElse(null);
        var estate = deceased == null ? null : IntestateEstateData.get(level.getServer()).find(deceased);
        return estate == null || !estate.contains("Receipt");
    }

    public static boolean lockedAt(ServerLevel level, BlockPos position) {
        if (locked(level.getBlockEntity(position))) return true;
        var state = level.getBlockState(position);
        return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && locked(level.getBlockEntity(ChestBlock.getConnectedBlockPos(position, state)));
    }

    public static boolean permitsTransfer(BlockEntity block, TransferRequest request) {
        if (!locked(block)) return true;
        var deceased = block.getPersistentData().read(SEAL, UUIDUtil.CODEC).orElse(null);
        if (deceased == null || !(block.getLevel() instanceof ServerLevel level)) return false;
        var estate = IntestateEstateData.get(level.getServer()).find(deceased);
        return estate != null && request.transferId().equals(estate.read("PendingId", UUIDUtil.CODEC).orElse(null))
                && request.identity().equals(estate.getCompoundOrEmpty("Pending"))
                && position(estate).equals(block.getBlockPos())
                && estate.getStringOr("Dimension", "").equals(level.dimension().identifier().toString());
    }

    static void verify(TempleRecord temple, UUID deceased, LivingEntity heir, LivingEntity clerk) {
        verify(temple, deceased, heir, clerk, null);
    }

    static void accompany(TempleRecord temple, UUID deceased, LivingEntity heir, ServerPlayer guide) {
        if (!(heir instanceof NpcBase npc) || npc.isNoAi() || npc.isPassenger())
            throw new IllegalStateException("请与能步行的原户继承人 NPC 当面交谈");
        var server = guide.level().getServer();
        var estate = eligible(server, IntestateEstateData.get(server), deceased, npc);
        UUID guideId = TestamentService.person(guide), heirId = TestamentService.person(npc);
        boolean minor = IntestateGuardianship.check(server, npc, heirId, guide);
        long now = server.overworld().getGameTime();
        if (estate.contains("Receipt")) throw new IllegalStateException("这份遗产已经交付");
        if (temple == null || npc.level() != guide.level() || !npc.level().dimension().identifier().toString().equals(temple.alms().dimension())
                || !nearGuide(npc, guide, 16) || !SocialLanguageData.get(server).canConverse(guideId, heirId)
                || HouseholdBereavement.report(server, guideId, deceased, now) == null
                || HouseholdBereavement.report(server, heirId, deceased, now) == null)
            throw new IllegalStateException("请先当面确认死讯，双方须在场且能听懂彼此");
        requireJurisdiction(server, estate, temple);
        var destination = temple.counter();
        if (IntestateDivision.ready(estate, temple.id(), heirId, guideId, minor)) {
            destination = inventory(server, estate, true).getBlockPos();
            if (!estate.getStringOr("Dimension", "").equals(npc.level().dimension().identifier().toString()))
                throw new IllegalStateException("原私仓在另一维度");
        } else if (estate.contains("Temple")) {
            if (!id(estate, "Temple").equals(temple.id())) throw new IllegalStateException("请使用原核验教区");
            if (IntestateGuardianship.representationMatches(estate, guideId, minor)) {
                var original = inventory(server, estate, true);
                if (original.getLevel() != npc.level()) throw new IllegalStateException("原私仓在另一维度");
                destination = original.getBlockPos();
            } else if (!minor && !estate.getBooleanOr("MinorGuardian", false)) {
                requireGuide(estate, guideId);
            }
        }
        boolean returningRelative = departedKin(estate).contains(heirId);
        int reach = returningRelative ? 256 : 64;
        if (destination.distSqr(npc.blockPosition()) > reach * reach
                || !returningRelative && !npc.level().hasChunkAt(destination))
            throw new IllegalStateException("办理地点超出可陪同行程，请先到原聚落附近");
        var visits = VISITS.computeIfAbsent(server, ignored -> new HashMap<>());
        visits.values().removeIf(visit -> visit.expiresAt() <= now);
        var existing = visits.get(heirId);
        if (existing != null && !existing.character().equals(guideId))
            throw new IllegalStateException("这位亲属正在与另一名陪同人办理");
        visits.put(heirId, new Visit(guide.getUUID(), guideId, destination, now + (returningRelative ? 6000 : 1200),
                returningRelative));
    }

    public static Visit visit(NpcBase npc) {
        if (!(npc.level() instanceof ServerLevel level)) return null;
        var server = level.getServer();
        var visits = VISITS.get(server);
        if (visits == null) return null;
        var visit = visits.get(npc.getCharacterId());
        if (visit == null) return null;
        if (npc.isNoAi() || !npc.isAlive() || npc.isSleeping() || npc.isPassenger() || npc.getTarget() != null
                || npc.getHealth() <= npc.getMaxHealth() * .25f || npc.isInWater()
                || NaturalVillageEconomyData.controls(server, npc.getCharacterId())) return null;
        var guide = level.getPlayerByUUID(visit.player());
        if (visit.expiresAt() <= level.getGameTime() || guide == null || guide.level() != level
                || !guide.isAlive() || guide.isSpectator()
                || !visit.character().equals(ReligionService.currentCharacter(guide))) {
            visits.remove(npc.getCharacterId());
            return null;
        }
        return npc.distanceToSqr(guide) <= 24 * 24 ? visit : null;
    }

    private static boolean nearGuide(NpcBase npc, ServerPlayer guide, double rangeSquared) {
        return npc.distanceToSqr(guide) <= rangeSquared && npc.hasLineOfSight(guide) && guide.hasLineOfSight(npc);
    }

    public record Visit(UUID player, UUID character, BlockPos destination, long expiresAt, boolean returningRelative) {}

    static void verifyFor(TempleRecord temple, UUID deceased, LivingEntity heir, LivingEntity clerk, ServerPlayer guide) {
        if (!(heir instanceof NpcBase)) throw new IllegalStateException("请与原户继承人 NPC 一同到场");
        verify(temple, deceased, heir, clerk, guide);
    }

    private static void verify(TempleRecord temple, UUID deceased, LivingEntity heir, LivingEntity clerk, ServerPlayer guide) {
        var server = heir.level().getServer();
        var data = IntestateEstateData.get(server);
        var estate = eligible(server, data, deceased, heir);
        requireSingle(estate);
        UUID heirId = TestamentService.person(heir);
        boolean minor = IntestateGuardianship.check(server, heir, heirId, guide);
        long now = server.overworld().getGameTime();
        if (temple == null) throw new IllegalStateException("找不到这间教区");
        UUID clerkId = TestamentService.person(clerk);
        requireJurisdiction(server, estate, temple);
        TestamentService.requireClerk(server, temple, clerk, now);
        TestamentService.meet(server, temple, heir, clerk);
        UUID guideId = null;
        if (guide != null) {
            guideId = TestamentService.person(guide);
            if (HouseholdBereavement.report(server, guideId, deceased, now) == null)
                throw new IllegalStateException("陪同人须持有这则死讯");
            TestamentService.meet(server, temple, guide, clerk);
            TestamentService.meet(server, temple, guide, heir);
        }
        reconcile(server, data, estate);
        if (estate.contains("Temple")) {
            if (!id(estate, "Temple").equals(temple.id())) throw new IllegalStateException("已有原教区核验记录");
            boolean changingRepresentation = minor || estate.getBooleanOr("MinorGuardian", false);
            if (changingRepresentation && !estate.contains("Receipt")) {
                var report = HouseholdBereavement.report(server, heirId, deceased, now);
                if (report == null) throw new IllegalStateException("须先取得能核对的死讯");
                TestamentService.requireNoOutstandingDebt(server, deceased);
                inventory(server, estate, true);
                estate.store("Guide", UUIDUtil.CODEC, guideId);
                if (minor) estate.putBoolean("MinorGuardian", true);
                else estate.remove("MinorGuardian");
                estate.store("Report", UUIDUtil.CODEC, report.id());
                estate.store("Verifier", UUIDUtil.CODEC, clerkId);
                estate.putLong("VerifiedAt", now);
                data.setDirty();
            } else {
                requireGuide(estate, guideId);
            }
            return;
        }
        var report = HouseholdBereavement.report(server, TestamentService.person(heir), deceased, now);
        if (report == null) throw new IllegalStateException("须亲眼见到或经目击者当面告知死讯");
        TestamentService.requireNoOutstandingDebt(server, deceased);
        inventory(server, estate, true);
        estate.store("Temple", UUIDUtil.CODEC, temple.id());
        estate.store("Verifier", UUIDUtil.CODEC, clerkId);
        estate.store("Report", UUIDUtil.CODEC, report.id());
        if (guideId != null) estate.store("Guide", UUIDUtil.CODEC, guideId);
        if (minor) estate.putBoolean("MinorGuardian", true);
        estate.putLong("VerifiedAt", now);
        data.setDirty();
        finishVisit(server, id(estate, "Heir"));
    }

    static UUID collect(UUID deceased, LivingEntity heir) {
        return collect(deceased, heir, null);
    }

    static UUID collectFor(UUID deceased, LivingEntity heir, ServerPlayer guide) {
        if (!(heir instanceof NpcBase)) throw new IllegalStateException("请与原户继承人 NPC 一同到场");
        return collect(deceased, heir, guide);
    }

    private static UUID collect(UUID deceased, LivingEntity heir, ServerPlayer guide) {
        var server = heir.level().getServer();
        var data = IntestateEstateData.get(server);
        var estate = eligible(server, data, deceased, heir);
        requireSingle(estate);
        if (!estate.contains("Temple")) throw new IllegalStateException("请先到原教区核验");
        UUID guideId = guide == null ? null : TestamentService.person(guide);
        requireGuide(estate, guideId);
        reconcile(server, data, estate);
        if (estate.contains("Receipt")) return id(estate, "Receipt");
        var temple = ReligionData.get(server).temple(id(estate, "Temple"));
        var authority = temple == null ? null : InstitutionData.get(server).institution(temple.id());
        if (authority == null || !authority.active() || !id(estate, "Settlement").equals(authority.settlementId()))
            throw new IllegalStateException("原教区的处分授权已失效");
        var original = inventory(server, estate, true);
        if (heir.level() != original.getLevel() || !ReligionService.interacting(heir, original.getBlockPos()))
            throw new IllegalStateException("请本人到死者原私仓领取");
        if (guide != null && (guide.level() != original.getLevel() || guide.distanceToSqr(heir) > 16
                || !guide.hasLineOfSight(heir) || !heir.hasLineOfSight(guide)
                || !ReligionService.interacting(guide, original.getBlockPos())
                || !SocialLanguageData.get(server).canConverse(guideId, id(estate, "Heir"))))
            throw new IllegalStateException("请陪同原继承人到私仓，并使用彼此听得懂的语言");
        IntestateGuardianship.requireAtStore((ServerLevel) original.getLevel(), original.getBlockPos(), heir, id(estate, "Heir"), estate);
        TestamentService.requireNoOutstandingDebt(server, deceased);
        var rights = RightsStateData.get(server);
        UUID source = source(estate), person = id(estate, "Heir");
        var destination = TestamentService.bag(rights, heir, person);
        long now = server.overworld().getGameTime();
        var request = new TransferRequest(UUID.randomUUID(), SubjectRef.character(IntestateGuardianship.initiator(estate, person)), TransferIntent.GIFT,
                legs(estate, destination.containerId(), server.registryAccess()),
                List.of(new ExpectedRevision(source, rights.context(source).revision()),
                        new ExpectedRevision(destination.containerId(), destination.revision())),
                token(deceased), now, Map.of(source, SubjectRef.character(deceased)));
        var receipt = submit(server, data, estate, request, Map.of(
                source, new TransferEndpoint(source, original),
                destination.containerId(), new TransferEndpoint(destination.containerId(), ReligionService.inventory(heir))), now);
        finishVisit(server, person);
        return receipt;
    }

    static UUID submit(MinecraftServer server, IntestateEstateData data, CompoundTag estate, TransferRequest request,
                       Map<UUID, TransferEndpoint> endpoints, long now) {
        estate.store("PendingId", UUIDUtil.CODEC, request.transferId());
        estate.put("Pending", request.identity());
        data.setDirty();
        var receipt = new TransferService(RightsStateData.get(server), TransferLedgerData.get(server)).submit(request, endpoints, now);
        reconcile(server, data, estate);
        if (!receipt.successful()) throw new IllegalStateException(receipt.reason());
        return receipt.transferId();
    }

    static void finishVisit(MinecraftServer server, UUID heir) {
        var visits = VISITS.get(server);
        if (visits != null) visits.remove(heir);
    }

    static void requireJurisdiction(MinecraftServer server, CompoundTag estate, TempleRecord temple) {
        var authority = InstitutionData.get(server).institution(temple.id());
        if (authority == null || !authority.active() || !id(estate, "Settlement").equals(authority.settlementId()))
            throw new IllegalStateException("请到原聚落有管辖权的教区核验");
    }

    private static void requireGuide(CompoundTag estate, UUID guide) {
        if (!java.util.Objects.equals(guide, estate.read("Guide", UUIDUtil.CODEC).orElse(null)))
            throw new IllegalStateException("请由教区记录的原陪同人办理");
    }

    static List<UUID> heirs(CompoundTag estate) {
        if (!estate.contains("Heirs")) return List.of(id(estate, "Heir"));
        return PersistentDataAccess.compounds(estate, "Heirs").stream().map(row -> id((CompoundTag) row, "Person")).toList();
    }

    private static List<UUID> departedKin(CompoundTag estate) {
        if (!estate.contains("DepartedKin")) return List.of();
        return PersistentDataAccess.compounds(estate, "DepartedKin").stream()
                .map(row -> id((CompoundTag) row, "Person")).toList();
    }

    public static boolean recordedDepartedKin(MinecraftServer server, UUID deceased, UUID relative) {
        var data = IntestateEstateData.existing(server);
        var estate = data == null ? null : data.find(deceased);
        return estate != null && departedKin(estate).contains(relative);
    }

    private static void requireSingle(CompoundTag estate) {
        if (estate.contains("Heirs")) throw new IllegalStateException("原户有多名亲属，请在教区核对共同分产份额");
    }

    static CompoundTag eligible(MinecraftServer server, IntestateEstateData data, UUID deceased, LivingEntity heir) {
        var estate = data.find(deceased);
        UUID person = TestamentService.person(heir);
        var relatives = estate == null ? List.<UUID>of() : heirs(estate);
        var characters = CharacterRegistryData.get(server);
        var original = characters.byId(deceased);
        if (!server.isSameThread() || estate == null || !relatives.contains(person)
                || characters.byId(person) == null || !characters.byId(person).alive() || original == null
                || original.alive() || original.deathGameTime() != estate.getLongOr("Death", -1))
            throw new IllegalStateException("没有可由本人办理的无遗嘱遗产");
        if (estate.contains("Receipt")) return estate;
        var households = HouseholdData.get(server);
        var home = households.byId(id(estate, "Household"));
        boolean registered = home != null && (home.contains(person) || departedKin(estate).contains(person));
        if (!registered || !home.contains(deceased)
                || !id(estate, "Settlement").equals(home.settlementId())
                || TestamentData.get(server).hasOpenDeed(deceased))
            throw new IllegalStateException("户籍或遗嘱记录有变化，遗产等待核对");
        return estate;
    }

    static BaseContainerBlockEntity inventory(MinecraftServer server, CompoundTag estate, boolean unspent) {
        var dimension = estate.getStringOr("Dimension", "");
        var position = position(estate);
        var level = com.jgeted.sagadyssey.social.needs.SupplyFlowService.level(server, dimension);
        var original = level == null ? null : privateStock(level, position);
        UUID deceased = id(estate, "Deceased"), source = source(estate);
        var rights = RightsStateData.get(server);
        var context = rights.context(source);
        if (original == null || !original.getPersistentData().read(SEAL, UUIDUtil.CODEC).filter(deceased::equals).isPresent()
                || !ownedBy(context, deceased))
            throw new IllegalStateException("原私仓暂不可用，或封存标记与物权已变化");
        if (unspent && (context.revision() != estate.getLongOr("StockRevision", -1)
                || !estate.getListOrEmpty("Items").equals(NaturalVillageEconomyData.items(original, server.registryAccess()))))
            throw new IllegalStateException("原私仓实物自死亡登记后有变化，须先核对");
        if (unspent) {
            long now = server.overworld().getGameTime();
            boolean held = rights.reservations().stream().anyMatch(r -> source.equals(r.containerId()) && r.activeAt(now));
            boolean encumbered = rights.claims().stream().filter(c -> source.equals(c.containerId())).anyMatch(c ->
                    c.slot() >= original.getContainerSize() || !c.fingerprint().matches(original.getItem(c.slot()))
                            || c.quantity() != original.getItem(c.slot()).getCount()
                            || !c.beneficialOwner().equals(context.defaultBeneficialOwner())
                            || !c.custodian().equals(context.custodian()) || !c.encumbrances().isEmpty()
                            || rights.claimsAt(source, c.slot(), c.fingerprint()).size() != 1);
            if (held || encumbered) throw new IllegalStateException("原私仓有预留、他人权属或未结负担");
        }
        return original;
    }

    private static BaseContainerBlockEntity privateStock(ServerLevel level, BlockPos position) {
        if (NaturalVillageEconomyData.protects(level.getServer(), level.dimension().identifier().toString(), position)
                || !level.hasChunkAt(position)) return null;
        var block = level.getBlockEntity(position);
        if (block instanceof BarrelBlockEntity barrel) return barrel;
        if (block instanceof ChestBlockEntity chest && chest.getBlockState().getValue(ChestBlock.TYPE) == ChestType.SINGLE)
            return chest;
        return null;
    }

    private static boolean ownedBy(ContainerContext context, UUID owner) {
        var principal = SubjectRef.character(owner);
        return context != null && context.accessPolicy() == AccessPolicy.PRIVATE
                && context.defaultBeneficialOwner().equals(principal) && context.custodian().equals(principal);
    }

    static void reconcile(MinecraftServer server, IntestateEstateData data, CompoundTag estate) {
        if (!estate.contains("PendingId")) return;
        UUID pending = id(estate, "PendingId");
        var ledger = TransferLedgerData.get(server);
        var receipt = ledger.receipt(pending);
        if (receipt == null || !receipt.lawful() || !estate.getCompoundOrEmpty("Pending").equals(ledger.requestIdentity(pending)))
            throw new IllegalStateException("原交付待核对，须找回同一实物回执");
        var request = estate.contains("Heirs") ? IntestateDivision.pendingRequest(estate, server.registryAccess())
                : pendingRequest(estate, server.registryAccess());
        if (receipt.successful()) {
            var original = inventory(server, estate, false);
            if (!original.isEmpty()) throw new IllegalStateException("原私仓与交付回执不一致");
            var rights = RightsStateData.get(server);
            for (var expected : request.expectedRevisions()) {
                var context = rights.context(expected.containerId());
                long revision = expected.revision() + 1;
                if (context == null || context.revision() < revision
                        || !Long.valueOf(revision).equals(receipt.finalRevisions().get(expected.containerId())))
                    throw new IllegalStateException("原物权与交付回执不一致");
            }
            estate.store("Receipt", UUIDUtil.CODEC, pending);
        }
        estate.remove("PendingId");
        estate.remove("Pending");
        data.setDirty();
    }

    static void validate(CompoundTag estate, HolderLookup.Provider registries) {
        UUID deceased = id(estate, "Deceased");
        var relatives = heirs(estate);
        var departed = departedKin(estate);
        if (relatives.contains(deceased) || estate.getLongOr("Death", -1) < 0 || estate.getLongOr("StockRevision", -1) < 0
                || !estate.contains("Position") || estate.getStringOr("Dimension", "").isBlank()
                || !relatives.containsAll(departed) || new HashSet<>(departed).size() != departed.size())
            throw new IllegalArgumentException("invalid intestacy record");
        id(estate, "Household");
        id(estate, "Settlement");
        stockItems(estate, registries);
        if (estate.contains("Heirs")) {
            IntestateDivision.validate(estate, registries);
            return;
        }
        UUID heir = relatives.getFirst();
        if (estate.contains("Temple")) {
            id(estate, "Temple");
            id(estate, "Verifier");
            id(estate, "Report");
            if (estate.contains("Guide") && id(estate, "Guide").equals(heir))
                throw new IllegalArgumentException("invalid intestacy guide");
            IntestateGuardianship.validate(estate, heir);
            if (estate.getLongOr("VerifiedAt", -1) < estate.getLongOr("Death", 0))
                throw new IllegalArgumentException("invalid intestacy verification");
        } else if (estate.contains("MinorGuardian")) {
            throw new IllegalArgumentException("unverified intestacy guardianship");
        }
        if (estate.contains("PendingId")) pendingRequest(estate, registries);
        if (estate.contains("Receipt")) {
            id(estate, "Receipt");
            if (!estate.contains("Temple") || estate.contains("PendingId"))
                throw new IllegalArgumentException("invalid intestacy receipt");
        }
    }

    private static TransferRequest pendingRequest(CompoundTag estate, HolderLookup.Provider registries) {
        var request = TransferRequest.fromIdentity(id(estate, "PendingId"), estate.getCompoundOrEmpty("Pending"), 0);
        UUID heir = id(estate, "Heir"), deceased = id(estate, "Deceased");
        if (request.legs().isEmpty()) throw new IllegalArgumentException("missing intestacy legs");
        UUID target = request.legs().getFirst().destinationContainerId();
        if (!estate.contains("Temple") || request.intent() != TransferIntent.GIFT
                || !request.initiatedBy().equals(SubjectRef.character(IntestateGuardianship.initiator(estate, heir)))
                || !request.authority().equals(token(deceased))
                || !request.sourceAuthorities().equals(Map.of(source(estate), SubjectRef.character(deceased)))
                || !target.equals(ContainerIds.playerPersonal(heir)) && !target.equals(ContainerIds.npcPersonal(heir))
                || !request.legs().equals(legs(estate, target, registries))
                || request.expectedRevisions().size() != 2
                || !request.expectedRevisions().contains(new ExpectedRevision(source(estate), estate.getLongOr("StockRevision", -1)))
                || request.expectedRevisions().stream().noneMatch(revision -> revision.containerId().equals(target)))
            throw new IllegalArgumentException("invalid intestacy transfer");
        return request;
    }

    private static List<TransferLeg> legs(CompoundTag estate, UUID target, HolderLookup.Provider registries) {
        var counts = new LinkedHashMap<ItemFingerprint, Integer>();
        for (var stack : stockItems(estate, registries))
            counts.merge(ItemFingerprint.of(stack), stack.getCount(), Integer::sum);
        return counts.entrySet().stream().map(entry -> new TransferLeg(source(estate), target, entry.getKey(), entry.getValue())).toList();
    }

    static List<ItemStack> stockItems(CompoundTag estate, HolderLookup.Provider registries) {
        var rows = PersistentDataAccess.compounds(estate, "Items");
        if (rows.isEmpty() || rows.size() > 27) throw new IllegalArgumentException("invalid private stock contents");
        var items = new java.util.ArrayList<ItemStack>();
        var seen = new HashSet<Integer>();
        for (var value : rows) {
            var row = (CompoundTag) value;
            var stack = MinecraftApi.parseItemOptional(registries, row.getCompoundOrEmpty("Stack"));
            int slot = row.getIntOr("Slot", -1);
            if (stack.isEmpty() || slot < 0 || slot >= 27 || !seen.add(slot))
                throw new IllegalArgumentException("invalid private stock stack");
            items.add(stack);
        }
        return List.copyOf(items);
    }

    static String token(UUID deceased) { return "intestate:" + deceased; }
    static BlockPos position(CompoundTag estate) { return BlockPos.of(estate.getLongOr("Position", 0)); }
    static UUID source(CompoundTag estate) {
        return ContainerIds.block("private_storage", estate.getStringOr("Dimension", ""), position(estate));
    }
}
