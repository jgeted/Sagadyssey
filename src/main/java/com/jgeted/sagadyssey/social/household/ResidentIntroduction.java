package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.core.structure.NaturalVillageBuilding;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLayout;
import com.jgeted.sagadyssey.core.structure.NaturalVillageLifeData;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.life.NpcWorkAuthority;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/** In-person consent and a local reference attached to the original worker application. */
public record ResidentIntroduction(UUID messenger, UUID sourceHead, UUID host, long releaseAt, long admissionAt) {
    private static final String KEY = "Introduction";

    public ResidentIntroduction {
        if (messenger == null || sourceHead == null || host == null || sourceHead.equals(host)
                || messenger.equals(sourceHead) || messenger.equals(host) || releaseAt < -1 || admissionAt < -1
                || admissionAt >= 0 && (releaseAt < 0 || admissionAt < releaseAt)) {
            throw new IllegalArgumentException("invalid resident introduction");
        }
    }

    @Nullable
    static ResidentIntroduction read(CompoundTag application) {
        if (!application.contains(KEY)) return null;
        var record = application.getCompoundOrEmpty(KEY);
        return new ResidentIntroduction(record.read("Messenger", UUIDUtil.CODEC).orElseThrow(),
                record.read("SourceHead", UUIDUtil.CODEC).orElseThrow(), record.read("Host", UUIDUtil.CODEC).orElseThrow(),
                record.getLongOr("ReleaseAt", -2), record.getLongOr("AdmissionAt", -2));
    }

    CompoundTag save() {
        var record = new CompoundTag();
        record.store("Messenger", UUIDUtil.CODEC, messenger);
        record.store("SourceHead", UUIDUtil.CODEC, sourceHead);
        record.store("Host", UUIDUtil.CODEC, host);
        record.putLong("ReleaseAt", releaseAt);
        record.putLong("AdmissionAt", admissionAt);
        return record;
    }

    void validateApplication(CompoundTag application) {
        long applied = application.getLongOr("Applied", -1);
        long deadline = application.getLongOr("Deadline", -1);
        UUID applicant = application.read("Person", UUIDUtil.CODEC).orElseThrow();
        if (applied < 0 || messenger.equals(applicant) || sourceHead.equals(applicant) || host.equals(applicant)
                || releaseAt >= 0 && (releaseAt < applied || releaseAt >= deadline)
                || admissionAt >= deadline || application.contains("Departed") && admissionAt < 0) {
            throw new IllegalArgumentException("introduction does not match original application");
        }
    }

    @Nullable
    String blocker(MinecraftServer server, NaturalVillageBuilding source, NaturalVillageBuilding target) {
        var households = HouseholdData.get(server);
        var from = households.byId(NaturalVillageLifeData.home(source));
        var to = households.byId(NaturalVillageLifeData.home(target));
        if (from == null || to == null || !sourceHead.equals(from.headCharacterId()) || !host.equals(to.headCharacterId()))
            return "原户主或接纳户主已经变化，原介绍不能转用";
        if (releaseAt < 0) return "等待介绍人与原户主当面确认";
        if (admissionAt < 0) return "等待介绍人取得接纳户主的确认";
        return null;
    }

    public static String offer(ServerPlayer messenger, NpcBase resident, UUID destination) {
        UUID guide = requireMeeting(messenger, resident);
        var server = messenger.level().getServer();
        var home = HouseholdData.get(server).forMember(resident.getCharacterId());
        var life = NpcLifeData.get(server).record(resident.getCharacterId());
        if (home == null || life == null || life.authority() != NpcWorkAuthority.INSTITUTION
                || !NpcBrainRuntime.isPlanned(resident) || resident.getProfession() != NpcProfession.WORKER
                || resident.getCommand() != NpcCommand.WORK || resident.isOwned() || resident.isNoAi() || resident.isBaby()
                || home.roleOf(resident.getCharacterId()) == HouseholdRole.MINOR_CHILD) {
            throw new IllegalStateException("这名居民目前无法商议林工迁居");
        }
        // A relationship or a prior face-to-face meeting gives the applicant a real reference.
        long now = messenger.level().getGameTime();
        var relation = life.relations().stream().filter(known -> guide.equals(known.otherCharacterId())).findFirst().orElse(null);
        if (relation != null && relation.strength() < 0) throw new IllegalStateException("这名居民不愿请你介绍");
        boolean familiar = relation != null && relation.strength() > 0
                || life.memories().stream().anyMatch(memory -> "player_conversation".equals(memory.type())
                        && guide.equals(memory.subjectCharacterId()) && memory.active(now));
        if (!familiar) throw new IllegalStateException("请先当面交谈，让林工知道你是谁");
        var sites = sites(server);
        var source = sites.stream().filter(site -> NaturalVillageLifeData.person(site, 2).equals(resident.getCharacterId())
                && NaturalVillageLifeData.home(site).equals(home.id())).findFirst()
                .orElseThrow(() -> new IllegalStateException("找不到原来登记的林工岗位"));
        var matches = sites.stream().filter(site -> site.settlementId().equals(destination)).limit(2).toList();
        if (matches.size() != 1) throw new IllegalStateException("目的地需要有一个明确的登记林工岗位");
        var target = matches.getFirst();
        var host = HouseholdData.get(server).byId(NaturalVillageLifeData.home(target));
        if (host == null || home.headCharacterId().equals(resident.getCharacterId())
                || !nearSite(resident, source) || !source.settlementId().equals(life.activeWorkplaceSettlementId())) {
            throw new IllegalStateException("原岗位或接纳户的登记条件不符");
        }
        if (home.headCharacterId().equals(host.headCharacterId()) || guide.equals(home.headCharacterId())
                || guide.equals(host.headCharacterId()) || resident.getCharacterId().equals(host.headCharacterId()))
            throw new IllegalStateException("介绍人、原户主和接纳户主须是不同的人");
        var introduction = new ResidentIntroduction(guide, home.headCharacterId(), host.headCharacterId(), -1, -1);
        String state = ResidentWorkMigrationData.get(server).requestIntroduction(server, resident.getCharacterId(), source, target, introduction);
        if ("UNSUPPORTED".equals(state) || "OTHER_APPLICATION_ACTIVE".equals(state) || "CONFLICTING_APPLICATION".equals(state)) {
            throw new IllegalStateException("当前无法为这两处登记岗位提交申请，或已有另一份申请");
        }
        return state;
    }

    public static boolean confirm(ServerPlayer messenger, UUID applicant, NpcBase head) {
        return confirm(messenger, applicant, head, false);
    }

    static boolean confirm(ServerPlayer messenger, UUID applicant, NpcBase head, boolean paidTrial) {
        UUID guide = requireMeeting(messenger, head);
        var server = messenger.level().getServer();
        var data = ResidentWorkMigrationData.existing(server);
        var application = data == null ? null : data.application(applicant);
        var introduction = application == null ? null : read(application);
        long now = messenger.level().getGameTime();
        if (introduction == null || !guide.equals(introduction.messenger()) || now >= application.getLongOr("Deadline", -1)
                || !application.getStringOr("State", "").equals("WAITING")) {
            throw new IllegalStateException("没有可以由本人递交的有效迁居介绍");
        }
        var source = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Source"));
        var target = NaturalVillageLifeData.decode(application.getCompoundOrEmpty("Destination"));
        var id = head.getCharacterId();
        if (!paidTrial && id.equals(introduction.sourceHead()) && headAt(server, head, source)) {
            if (introduction.releaseAt() < 0) {
                data.updateIntroduction(applicant, introduction, new ResidentIntroduction(guide, id, introduction.host(), now, -1));
            }
            return false;
        }
        var originalHome = HouseholdData.get(server).byId(NaturalVillageLifeData.home(source));
        if (!id.equals(introduction.host()) || !headAt(server, head, target) || introduction.releaseAt() < 0
                || originalHome == null || !introduction.sourceHead().equals(originalHome.headCharacterId())) {
            throw new IllegalStateException("须先在原聚落取得原户主确认，再到接纳户主面前递交");
        }
        if (introduction.admissionAt() >= 0) {
            if (paidTrial != application.contains(ResidentPaidTrial.KEY))
                throw new IllegalStateException("接纳方式已经确定");
            return true;
        }
        var trial = ResidentWorkTrial.read(application);
        if (trial != null && trial.verifiedAt() < 0)
            throw new IllegalStateException("请先由接纳户主验收原林工的新试作");
        var guarantee = ResidentProvisionGuarantee.read(application);
        if (guarantee != null && guarantee.fulfilledAt() < 0)
            throw new IllegalStateException("接纳须等待担保人实际交付约定口粮，或撤回尚未交付的承诺");
        var approved = new ResidentIntroduction(guide, introduction.sourceHead(), id, introduction.releaseAt(), now);
        if (paidTrial) {
            data.bookPaidTrial(server, applicant, application, approved);
            return true;
        }
        String blocker = data.introductionReadiness(server, applicant);
        if (blocker != null) throw new IllegalStateException(blocker);
        data.updateIntroduction(applicant, introduction, approved);
        return true;
    }

    /** A participant's private view of this application. */
    @Nullable
    public static ResidentIntroduction forViewer(CompoundTag application, UUID viewer) {
        var introduction = read(application);
        if (introduction == null || !viewer.equals(introduction.messenger()) && !viewer.equals(introduction.sourceHead())
                && !viewer.equals(introduction.host())) return null;
        return introduction;
    }

    void recordArrival(MinecraftServer server, UUID applicant, UUID applicationId, long now) {
        var lives = NpcLifeData.get(server);
        lives.remember(applicant, new NpcMemoryRecord(
                "resident_introduction:" + applicationId, messenger, "在介绍下完成实际迁居与岗位交接",
                5, 20, now, now + 72_000), now);
    }

    static UUID requireMeeting(ServerPlayer messenger, NpcBase npc) {
        UUID guide = ReligionService.currentCharacter(messenger);
        if (guide == null || messenger.isSpectator() || !npc.isAlive() || npc.isSleeping() || npc.getTarget() != null
                || npc.level() != messenger.level() || npc.distanceToSqr(messenger) > 16
                || !npc.hasLineOfSight(messenger) || !messenger.hasLineOfSight(npc)
                || !SocialLanguageData.get(messenger.level().getServer()).canConverse(guide, npc.getCharacterId())) {
            throw new IllegalStateException("请当面找清醒且能听懂你的当事人");
        }
        return guide;
    }

    static List<NaturalVillageBuilding> sites(MinecraftServer server) {
        var villages = NaturalVillageLifeData.existing(server);
        return villages == null ? List.of() : villages.villages().stream()
                .filter(tag -> tag.getBooleanOr("Ready", false)).map(NaturalVillageLifeData::decode)
                .filter(site -> site.templateId().equals(NaturalVillageLayout.WOOD_V2.toString())).toList();
    }

    static boolean headAt(MinecraftServer server, NpcBase head, NaturalVillageBuilding site) {
        var household = HouseholdData.get(server).byId(NaturalVillageLifeData.home(site));
        return household != null && household.headCharacterId().equals(head.getCharacterId()) && nearSite(head, site);
    }

    private static boolean nearSite(NpcBase npc, NaturalVillageBuilding site) {
        return site.dimension().equals(npc.level().dimension().identifier().toString())
                && npc.blockPosition().distSqr(site.buildingOrigin()) <= 64 * 64;
    }
}
