package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.knowledge.BeliefRecord;
import com.jgeted.sagadyssey.knowledge.DisclosurePolicy;
import com.jgeted.sagadyssey.knowledge.FactKey;
import com.jgeted.sagadyssey.knowledge.KnowledgeSourceKind;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.knowledge.PrecisionBand;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRecord;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.life.IntestateEstateService;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Private knowledge acquired by witnessing a registered death or hearing its eyewitness in person. */
public final class HouseholdBereavement {
    private static final String DEATH_REPORT = "church.death_report";
    private static final String WITNESSED = "实际到场目击";
    public static final String LOSS_MEMORY = "household_bereavement";
    public static final String FUNERAL_MEMORY = "household_funeral";

    private HouseholdBereavement() {}

    public static void observeDeath(ServerLevel level, LivingEntity body, UUID deceased) {
        var registeredDeath = confirmedDeath(level.getServer(), deceased, level.getGameTime());
        // The lifecycle callback records death before the native body necessarily enters its dying state.
        if (registeredDeath == null || registeredDeath.deathGameTime() != level.getGameTime()
                || body instanceof NpcBase npc && !npc.getCharacterId().equals(deceased)) return;
        for (var witness : level.getEntitiesOfClass(LivingEntity.class, body.getBoundingBox().inflate(8),
                other -> other != body && other.isAlive() && !other.isSleeping() && !other.isSpectator()
                        && other.distanceToSqr(body) <= 64 && other.hasLineOfSight(body)
                        && (other instanceof NpcBase || other instanceof net.minecraft.server.level.ServerPlayer))) {
            observe(level, witness, registeredDeath);
        }
    }

    private static void observe(ServerLevel level, LivingEntity witness, CharacterRecord death) {
        UUID deceased = death.id();
        UUID witnessId = ReligionService.currentCharacter(witness);
        long now = level.getGameTime();
        var server = level.getServer();
        if (witnessId == null || witnessId.equals(deceased)) return;
        var knowledge = KnowledgeStateData.get(server);
        if (witnessReport(knowledge, witnessId, death, now) == null) {
            knowledge.observe(witnessId, new FactKey(deceased, DEATH_REPORT, ""), "本人在场目击人物死亡",
                    PrecisionBand.CATEGORY, 1, WITNESSED, now, 0, DisclosurePolicy.PRIVATE);
        }
        if (witness instanceof NpcBase npc && belongsToHousehold(server, witnessId, deceased))
            remember(server, npc.getCharacterId(), deceased, LOSS_MEMORY, "亲眼见到同户者去世", now);
    }

    public static boolean notify(LivingEntity witness, LivingEntity listener, UUID deceased) {
        if (!(witness.level() instanceof ServerLevel level) || !canSpeak(witness, listener))
            throw new IllegalStateException("请走到清醒的收讯人身边，当面告知");
        var server = level.getServer();
        var speaker = ReligionService.currentCharacter(witness);
        var recipient = ReligionService.currentCharacter(listener);
        long now = level.getGameTime();
        if (speaker == null || recipient == null || speaker.equals(recipient)
                || !SocialLanguageData.get(server).canConverse(speaker, recipient))
            throw new IllegalStateException("双方须有当前人物身份并能听懂彼此");
        var death = confirmedDeath(server, deceased, now);
        var knowledge = KnowledgeStateData.get(server);
        var source = death == null ? null : witnessReport(knowledge, speaker, death, now);
        boolean sameHousehold = belongsToHousehold(server, recipient, deceased);
        if (source == null || !sameHousehold && !IntestateEstateService.recordedDepartedKin(server, deceased, recipient))
            throw new IllegalStateException("只有实际目击者可以当面通知同户者或继承记录中的迁出亲属");
        if (report(server, recipient, deceased, now) != null) return false;
        knowledge.testimony(recipient, speaker, source.key(), sameHousehold ? "从目击者当面获知同户者去世" : "从目击者当面获知原户亲属去世",
                PrecisionBand.CATEGORY, .85, now, 0, DisclosurePolicy.PRIVATE);
        if (listener instanceof NpcBase)
            remember(server, recipient, deceased, LOSS_MEMORY, sameHousehold ? "当面听到同户者去世的消息" : "当面听到原户亲属去世的消息", now);
        return true;
    }

    public static void afterConversation(ServerLevel level, NpcBase first, NpcBase second, long now) {
        tellHouseholdMember(level, first, second, now);
        tellHouseholdMember(level, second, first, now);
    }

    private static void tellHouseholdMember(ServerLevel level, NpcBase witness, NpcBase listener, long now) {
        if (!canSpeak(witness, listener)) return;
        var server = level.getServer();
        var home = HouseholdData.get(server).forMember(listener.getCharacterId());
        if (home == null) return;
        var knowledge = KnowledgeStateData.get(server);
        for (var member : home.members()) {
            UUID deceased = member.characterId();
            var death = confirmedDeath(server, deceased, now);
            if (death == null || witnessReport(knowledge, witness.getCharacterId(), death, now) == null
                    || report(server, listener.getCharacterId(), deceased, now) != null) continue;
            notify(witness, listener, deceased);
            return;
        }
        for (var death : knownDeaths(server, witness.getCharacterId(), now)) {
            if (witnessReport(knowledge, witness.getCharacterId(), death, now) != null
                    && IntestateEstateService.recordedDepartedKin(server, death.id(), listener.getCharacterId())
                    && report(server, listener.getCharacterId(), death.id(), now) == null) {
                notify(witness, listener, death.id());
                return;
            }
        }
    }

    @Nullable
    public static BeliefRecord report(MinecraftServer server, UUID person, UUID deceased, long now) {
        var death = confirmedDeath(server, deceased, now);
        if (death == null) return null;
        var knowledge = KnowledgeStateData.get(server);
        var direct = witnessReport(knowledge, person, death, now);
        if (direct != null) return direct;
        if (!belongsToHousehold(server, person, deceased)
                && !IntestateEstateService.recordedDepartedKin(server, deceased, person)) return null;
        return knowledge.beliefsAbout(person, deceased).stream().filter(belief ->
                belief.key().predicate().equals(DEATH_REPORT) && belief.source() == KnowledgeSourceKind.TESTIMONY
                        && belief.disclosure() == DisclosurePolicy.PRIVATE && belief.learnedAt() >= death.deathGameTime()
                        && belief.lastConfirmedAt() <= now && !belief.staleAt(now)
                        && belief.provenanceChain().size() == 1
                        && witnessReport(knowledge, belief.provenanceChain().getFirst(), death, now) != null)
                .findFirst().orElse(null);
    }

    @Nullable
    private static BeliefRecord witnessReport(KnowledgeStateData knowledge, UUID person, CharacterRecord death, long now) {
        return knowledge.beliefsAbout(person, death.id()).stream().filter(belief ->
                belief.key().predicate().equals(DEATH_REPORT) && belief.source() == KnowledgeSourceKind.OBSERVATION
                        && belief.disclosure() == DisclosurePolicy.PRIVATE && belief.sourceLabel().equals(WITNESSED)
                        && belief.learnedAt() == death.deathGameTime() && belief.lastConfirmedAt() <= now
                        && !belief.staleAt(now)).findFirst().orElse(null);
    }

    public static boolean belongsToHousehold(MinecraftServer server, UUID person, UUID deceased) {
        var household = HouseholdData.get(server).forMember(deceased);
        var character = CharacterRegistryData.get(server).byId(person);
        return household != null && household.contains(person) && character != null && character.alive();
    }

    public static List<CharacterRecord> knownDeaths(MinecraftServer server, UUID person, long now) {
        if (person == null) return List.of();
        return KnowledgeStateData.get(server).beliefsKnownBy(person).stream()
                .filter(belief -> belief.key().predicate().equals(DEATH_REPORT))
                .map(belief -> belief.key().subjectId()).distinct()
                .filter(deceased -> report(server, person, deceased, now) != null)
                .map(deceased -> CharacterRegistryData.get(server).byId(deceased))
                .sorted(java.util.Comparator.comparingLong(CharacterRecord::deathGameTime).reversed()
                        .thenComparing(CharacterRecord::id)).limit(12).toList();
    }

    @Nullable
    private static CharacterRecord confirmedDeath(MinecraftServer server, UUID person, long now) {
        var record = CharacterRegistryData.get(server).byId(person);
        return record != null && !record.alive() && record.deathGameTime() >= 0 && record.deathGameTime() <= now ? record : null;
    }

    public static void rememberFuneral(MinecraftServer server, UUID person, UUID deceased, long now) {
        if (belongsToHousehold(server, person, deceased) && report(server, person, deceased, now) != null)
            remember(server, person, deceased, FUNERAL_MEMORY, "实际参加同户者的丧礼", now);
    }

    private static void remember(MinecraftServer server, UUID person, UUID deceased, String type, String summary, long now) {
        var lives = NpcLifeData.get(server);
        var life = lives.record(person);
        if (life != null && life.memories().stream().noneMatch(memory -> type.equals(memory.type())
                && Objects.equals(memory.subjectCharacterId(), deceased))) {
            lives.remember(person, new NpcMemoryRecord(type, deceased, summary, -12, 35, now, now + 72_000), now);
        }
    }

    private static boolean canSpeak(LivingEntity first, LivingEntity second) {
        return first != second && first.isAlive() && second.isAlive() && !first.isSpectator() && !second.isSpectator()
                && !first.isSleeping() && !second.isSleeping() && first.level() == second.level()
                && first.distanceToSqr(second) <= 16 && first.hasLineOfSight(second) && second.hasLineOfSight(first)
                && !(first instanceof NpcBase npc && npc.getTarget() != null)
                && !(second instanceof NpcBase npc && npc.getTarget() != null);
    }
}
