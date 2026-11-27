package com.jgeted.sagadyssey.knowledge;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** A bounded direct exchange, used only once both participants have completed an in-world conversation. */
public final class LocalNewsService {
    private static final Map<ServerPlayer, Long> NEXT_AMBIENT = new WeakHashMap<>();
    private LocalNewsService() {}

    public static boolean shareable(BeliefRecord belief) {
        return belief.disclosure() != DisclosurePolicy.PRIVATE
                && switch (belief.key().predicate()) {
                    case "housing_work_opportunity", "religion.alms_event", "church.archive_availability",
                         "road.water", "farm.trample" -> true;
                    default -> false;
                };
    }

    public static void exchange(ServerLevel level, NpcBase a, NpcBase b, long now) {
        if (!com.jgeted.sagadyssey.core.config.SagadysseyConfig.ENABLE_NPC_SOCIAL_ACTIVITY.get()) return;
        if (a.level() != level || b.level() != level || !a.isAlive() || !b.isAlive()
                || a.isSleeping() || b.isSleeping() || a.distanceToSqr(b) > 16
                || !a.hasLineOfSight(b) || !b.hasLineOfSight(a)) return;
        KnowledgeStateData data = KnowledgeStateData.get(level.getServer());
        UUID aId = a.getCharacterId();
        UUID bId = b.getCharacterId();
        var languages = SocialLanguageData.get(level.getServer());
        Language spoken = null;
        for (Language language : Language.values()) {
            if (languages.canHear(aId, bId, language) && languages.canHear(bId, aId, language)) {
                spoken = language;
                break;
            }
        }
        if (spoken == null) return;
        var aNews = latest(data, aId, now);
        var bNews = latest(data, bId, now);
        if (aNews != null && data.relay(aNews, bId, now)) overhear(level, a, aNews, languages, spoken, data, now);
        if (bNews != null && data.relay(bNews, aId, now)) overhear(level, b, bNews, languages, spoken, data, now);
    }

    private static void overhear(ServerLevel level, NpcBase speaker, BeliefRecord report,
                                  SocialLanguageData languages, Language spoken, KnowledgeStateData data, long now) {
        if (report.disclosure() != DisclosurePolicy.PUBLIC) return;
        for (var player : level.getEntitiesOfClass(ServerPlayer.class, speaker.getBoundingBox().inflate(4))) {
            if (!player.isAlive() || player.isSpectator() || player.distanceToSqr(speaker) > 16
                    || now < NEXT_AMBIENT.getOrDefault(player, 0L) || !speaker.hasLineOfSight(player)) continue;
            UUID person = CharacterRegistry.currentId(player);
            if (person == null || !languages.canHear(speaker.getCharacterId(), person, spoken)
                    || !data.relay(report, person, now)) continue;
            player.displayClientMessage(Component.translatable("dialogue.sagadyssey.social.ambient",
                    speaker.getDisplayName(), speech(report, data.isCorrection(report.id()))), true);
            NEXT_AMBIENT.put(player, now + 200);
        }
    }

    public static Component speech(BeliefRecord report, boolean correction) {
        boolean road = report.key().predicate().equals("road.water");
        if (correction) return Component.translatable("dialogue.sagadyssey.social."
                + (road ? "news.road_correction" : "news.correction"));
        String subject = switch (report.key().predicate()) {
            case "housing_work_opportunity" -> "housing";
            case "church.archive_availability" -> report.displayValue().equals("PRESENT") ? "archive_present" : "archive_missing";
            case "road.water" -> report.displayValue().equals("WATER") ? "road_water" : "road_clear";
            case "farm.trample" -> "trample";
            default -> "alms";
        };
        String wording = report.source() == KnowledgeSourceKind.OBSERVATION ? ".observed" : ".reported";
        return Component.translatable("dialogue.sagadyssey.social.news." + subject + wording);
    }

    public static boolean tell(ServerPlayer speaker, UUID speakerId, NpcBase listener, long now) {
        if (!speaker.isAlive() || !listener.isAlive() || listener.isSleeping()
                || speaker.level() != listener.level() || speaker.distanceToSqr(listener) > 36
                || !speaker.hasLineOfSight(listener) || !listener.hasLineOfSight(speaker)
                || !com.jgeted.sagadyssey.social.character.CharacterRegistry.isCurrentCharacter(speaker, speakerId)
                || !SocialLanguageData.get(speaker.level().getServer()).canConverse(speakerId, listener.getCharacterId())) {
            return false;
        }
        var data = KnowledgeStateData.get(speaker.level().getServer());
        var source = latest(data, speakerId, now);
        return source != null && data.relay(source, listener.getCharacterId(), now);
    }

    private static BeliefRecord latest(KnowledgeStateData data, UUID speaker, long now) {
        return data.beliefsKnownBy(speaker).stream().filter(LocalNewsService::shareable)
                .filter(belief -> !belief.staleAt(now) && belief.lastConfirmedAt() <= now)
                .max(Comparator.comparingLong(BeliefRecord::lastConfirmedAt)
                        .thenComparingLong(BeliefRecord::revision).thenComparing(BeliefRecord::id)).orElse(null);
    }
}
