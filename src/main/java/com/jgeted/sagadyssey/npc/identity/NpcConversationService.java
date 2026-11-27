package com.jgeted.sagadyssey.npc.identity;

import com.jgeted.sagadyssey.Sagadyssey;
import com.jgeted.sagadyssey.knowledge.KnowledgeSourceKind;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcLifeRecord;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Main-thread conversation state for a player speaking to a loaded NPC. */
@EventBusSubscriber(modid = Sagadyssey.MOD_ID)
public final class NpcConversationService {
    public static final double MAX_DISTANCE_SQUARED = 36.0;
    private static final long SESSION_TIMEOUT = 1_200L;
    private static final String CONVERSATION_MEMORY = "player_conversation";
    private static final List<NpcConversationAction> TOPICS = List.of(
            NpcConversationAction.WORK, NpcConversationAction.BACKGROUND, NpcConversationAction.NEWS,
            NpcConversationAction.RECENT_LIFE);
    private static final List<NpcConversationAction> FOLLOW_UP =
            List.of(NpcConversationAction.SOURCE, NpcConversationAction.TOPICS);
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();

    private NpcConversationService() {}

    public static Response respond(ServerPlayer viewer, NpcBase npc, UUID conversationId,
                                   int revision, NpcConversationAction action) {
        UUID viewerId = CharacterRegistry.currentId(viewer);
        Session current = SESSIONS.get(viewer);
        if (viewerId == null || !canSpeak(viewer, npc)) {
            close(viewer, conversationId);
            return end("unavailable");
        }
        if (!SocialLanguageData.get(viewer.level().getServer()).canConverse(viewerId, npc.getCharacterId())) {
            close(viewer, conversationId);
            return end("language_barrier");
        }
        long now = viewer.level().getGameTime();
        if (action == NpcConversationAction.OPEN) {
            if (revision != 0 || (current != null && current.id().equals(conversationId))) {
                return end("expired");
            }
            return open(viewer, viewerId, npc, conversationId, now);
        }
        if (current == null || !current.matches(conversationId, viewerId, npc, revision, now)
                || !current.choices().contains(action)) {
            return end("expired");
        }
        Component busy = NpcDialogue.busyLine(npc);
        if (busy != null) {
            close(viewer, conversationId);
            return new Response(busy, List.of());
        }
        return switch (action) {
            case WORK -> {
                var answer = NpcDialogue.work(npc);
                var choices = new ArrayList<NpcConversationAction>();
                choices.add(NpcConversationAction.WHY);
                if (answer.source() != null) choices.add(NpcConversationAction.SOURCE);
                if (NpcDialogue.canInspectTool(viewer, npc)) choices.add(NpcConversationAction.INSPECT_TOOL);
                choices.add(NpcConversationAction.TOPICS);
                yield advance(viewer, current, answer.line(), List.copyOf(choices), answer.source(), now);
            }
            case WHY -> answer(viewer, npc, current, NpcDialogue.workReason(npc), now);
            case INSPECT_TOOL -> answer(viewer, npc, current, NpcDialogue.inspectTool(viewer, npc), now);
            case BACKGROUND -> {
                var answer = NpcDialogue.background(viewer, viewerId, npc);
                var choices = answer.source() == null
                        ? List.of(NpcConversationAction.LOCAL_AFFAIRS, NpcConversationAction.TOPICS)
                        : List.of(NpcConversationAction.SOURCE, NpcConversationAction.LOCAL_AFFAIRS, NpcConversationAction.TOPICS);
                yield advance(viewer, current, answer.line(), choices, answer.source(), now);
            }
            case LOCAL_AFFAIRS -> answer(viewer, npc, current, NpcDialogue.localAffairs(viewerId, npc), now);
            case NEWS -> {
                var answer = NpcDialogue.news(viewer, npc, now);
                rememberMeeting(viewer, npc, current.viewer(), now);
                var choices = answer.source() == null
                        ? List.of(NpcConversationAction.SHARE_NEWS, NpcConversationAction.TOPICS)
                        : List.of(NpcConversationAction.SOURCE, NpcConversationAction.SHARE_NEWS, NpcConversationAction.TOPICS);
                Component line = rememberNews(viewer, npc, current.viewer(), answer, now);
                yield advance(viewer, current, line, choices, answer.source(), now);
            }
            case SHARE_NEWS -> {
                boolean told = com.jgeted.sagadyssey.knowledge.LocalNewsService.tell(viewer, viewerId, npc, now);
                yield advance(viewer, current, NpcDialogue.text(told ? "news.heard" : "news.nothing_new"),
                        TOPICS, null, now);
            }
            case RECENT_LIFE -> answer(viewer, npc, current, NpcDialogue.recentLife(viewer, viewerId, npc, now), now);
            case SOURCE -> advance(viewer, current, NpcDialogue.source(current.source()), TOPICS, null, now);
            case TOPICS -> advance(viewer, current, NpcDialogue.text("topics"), TOPICS, null, now);
            default -> end("expired");
        };
    }

    private static Response open(ServerPlayer viewer, UUID viewerId, NpcBase npc,
                                 UUID conversationId, long now) {
        Component busy = NpcDialogue.busyLine(npc);
        if (busy != null) return new Response(busy, List.of());
        if (SESSIONS.entrySet().stream().anyMatch(entry -> entry.getKey() != viewer
                && entry.getValue().speaker().equals(npc.getCharacterId())
                && entry.getValue().speakerBody().equals(npc.getUUID())
                && entry.getValue().expiresAt() >= now
                && canSpeak(entry.getKey(), npc)
                && CharacterRegistry.isCurrentCharacter(entry.getKey(), entry.getValue().viewer()))) {
            return end("occupied");
        }
        NpcLifeRecord life = NpcLifeData.get(viewer.level().getServer()).record(npc.getCharacterId());
        boolean familiar = familiar(life, viewerId, now);
        NpcMemoryRecord last = lastMeeting(life, viewerId, now);
        Component greeting = last != null && now - last.happenedAt() >= 48_000
                ? NpcDialogue.text("welcome_days", (int) ((now - last.happenedAt()) / 24_000))
                : NpcDialogue.text(familiar ? "welcome_back" : "welcome");
        rememberMeeting(viewer, npc, viewerId, now);
        SESSIONS.put(viewer, new Session(conversationId, viewerId, npc.getCharacterId(), npc.getUUID(),
                1, now + SESSION_TIMEOUT, TOPICS, null));
        return new Response(greeting, TOPICS);
    }

    private static boolean canSpeak(ServerPlayer viewer, NpcBase npc) {
        return viewer.isAlive() && !viewer.isSpectator() && npc.isAlive()
                && viewer.level() == npc.level() && viewer.distanceToSqr(npc) <= MAX_DISTANCE_SQUARED
                && viewer.hasLineOfSight(npc) && npc.hasLineOfSight(viewer);
    }

    private static Response answer(ServerPlayer viewer, NpcBase npc, Session current,
                                   NpcDialogue.Answer answer, long now) {
        rememberMeeting(viewer, npc, current.viewer(), now);
        List<NpcConversationAction> choices = answer.source() == null ? TOPICS : FOLLOW_UP;
        return advance(viewer, current, answer.line(), choices, answer.source(), now);
    }

    private static Response advance(ServerPlayer viewer, Session current, Component line,
                                    List<NpcConversationAction> choices, @Nullable KnowledgeSourceKind source,
                                    long now) {
        SESSIONS.put(viewer, new Session(current.id(), current.viewer(), current.speaker(), current.speakerBody(),
                current.revision() + 1, now + SESSION_TIMEOUT, choices, source));
        return new Response(line, choices);
    }

    private static boolean familiar(@Nullable NpcLifeRecord life, UUID viewerId, long now) {
        return life != null && (life.relations().stream().anyMatch(relation -> viewerId.equals(relation.otherCharacterId()))
                || life.memories().stream().anyMatch(memory -> viewerId.equals(memory.subjectCharacterId())
                        && memory.active(now)));
    }

    private static void rememberMeeting(ServerPlayer viewer, NpcBase npc, UUID viewerId, long now) {
        NpcLifeData lives = NpcLifeData.get(viewer.level().getServer());
        NpcLifeRecord life = lives.record(npc.getCharacterId());
        if (life == null) return;
        var prior = lastMeeting(life, viewerId, now);
        if (prior != null && now - prior.happenedAt() < 200) return;
        // Ordinary meetings must leave room for memories of actions and commitments.
        List<NpcMemoryRecord> active = life.memories().stream().filter(memory -> memory.active(now)).toList();
        if (prior == null && (active.size() >= 12
                || active.stream().filter(memory -> memory.type().equals(CONVERSATION_MEMORY)).count() >= 4)) {
            return;
        }
        lives.remember(npc.getCharacterId(), new NpcMemoryRecord(
                CONVERSATION_MEMORY, viewerId, "Met in person", 0, 0, now, now + 72_000L), now);
    }

    private static @Nullable NpcMemoryRecord lastMeeting(@Nullable NpcLifeRecord life, UUID viewer, long now) {
        if (life == null) return null;
        return life.memories().stream().filter(memory -> CONVERSATION_MEMORY.equals(memory.type())
                && viewer.equals(memory.subjectCharacterId()) && memory.active(now)).findFirst().orElse(null);
    }

    private static Component rememberNews(ServerPlayer viewer, NpcBase npc, UUID viewerId,
                                          NpcDialogue.Answer answer, long now) {
        var belief = answer.report();
        if (belief == null) return answer.line();
        var server = viewer.level().getServer();
        var lives = NpcLifeData.get(server);
        var record = lives.record(npc.getCharacterId());
        String kind = "player_news:" + belief.id() + ":" + belief.revision();
        if (record != null && record.memories().stream().anyMatch(memory ->
                memory.type().equals(kind) && viewerId.equals(memory.subjectCharacterId()) && memory.active(now))) {
            return NpcDialogue.text("news.already_told", answer.line());
        }
        if (KnowledgeStateData.get(server).relay(belief, viewerId, now) && record != null
                && record.memories().stream().filter(memory -> memory.type().startsWith("player_news:") && memory.active(now)).count() < 4) {
            lives.remember(npc.getCharacterId(), new NpcMemoryRecord(kind, viewerId,
                    "Told this listener the current report", 0, 0, now, now + 24_000), now);
        }
        return answer.line();
    }

    public static void close(ServerPlayer viewer, UUID conversationId) {
        Session current = SESSIONS.get(viewer);
        if (current != null && current.id().equals(conversationId)) SESSIONS.remove(viewer);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SESSIONS.remove(player);
    }

    private static Response end(String key) {
        return new Response(NpcDialogue.text(key), List.of());
    }

    public record Response(Component line, List<NpcConversationAction> choices) {}

    private record Session(UUID id, UUID viewer, UUID speaker, UUID speakerBody, int revision,
                           long expiresAt, List<NpcConversationAction> choices,
                           @Nullable KnowledgeSourceKind source) {
        boolean matches(UUID requestedId, UUID viewerId, NpcBase npc, int requestedRevision, long now) {
            return id.equals(requestedId) && viewer.equals(viewerId) && speaker.equals(npc.getCharacterId())
                    && speakerBody.equals(npc.getUUID()) && revision == requestedRevision && expiresAt >= now;
        }
    }
}
