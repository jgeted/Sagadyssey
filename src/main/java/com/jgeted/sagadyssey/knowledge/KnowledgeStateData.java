package com.jgeted.sagadyssey.knowledge;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** World-persistent subjective knowledge. Truth remains in its owning domain model. */
public final class KnowledgeStateData extends NbtSavedData {
    public static final String DATA_NAME = "sagadyssey_knowledge_v2";
    public static final Factory<KnowledgeStateData> FACTORY =
            new Factory<>(KnowledgeStateData::new, KnowledgeStateData::load);

    private final Map<UUID, BeliefRecord> beliefs = new LinkedHashMap<>();
    private final Map<UUID, Relay> relays = new LinkedHashMap<>();
    private final List<BeliefRecord> superseded = new ArrayList<>();

    public static KnowledgeStateData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY.type(DATA_NAME));
    }

    public Collection<BeliefRecord> beliefs() { return List.copyOf(beliefs.values()); }

    public List<BeliefRecord> beliefsKnownBy(UUID knowerId) {
        return beliefs.values().stream()
                .filter(value -> value.knowerId().equals(knowerId))
                .toList();
    }

    public List<BeliefRecord> superseded(UUID beliefId) {
        return superseded.stream().filter(record -> record.id().equals(beliefId)).toList();
    }

    /** A direct recheck can reduce confidence. Retellings cannot rewrite their source. */
    @Nullable
    public BeliefRecord correct(UUID knower, UUID id, long revision, String replacement,
                               PrecisionBand precision, double confidence, long now, long validForTicks) {
        BeliefRecord old = beliefs.get(id);
        if (old == null || !old.knowerId().equals(knower) || old.revision() != revision
                || relays.containsKey(id) || now < old.lastConfirmedAt()) return null;
        BeliefRecord updated = new BeliefRecord(id, knower, old.key(), replacement, precision, confidence,
                old.source(), old.sourceLabel(), old.provenanceChain(), old.learnedAt(), now,
                validForTicks > 0 ? now + validForTicks : null, old.disclosure(), revision + 1);
        superseded.add(old);
        beliefs.put(id, updated);
        setDirty();
        return updated;
    }

    public boolean isCorrection(UUID beliefId) {
        Relay relay = relays.get(beliefId);
        if (relay != null) return relay.corrected();
        return superseded.stream().anyMatch(record -> record.id().equals(beliefId));
    }

    /** The caller verifies a real, eligible recipient before passing on a disclosable record. */
    public boolean relay(BeliefRecord source, UUID listener, long now) {
        if (listener.equals(source.knowerId()) || !source.equals(beliefs.get(source.id()))
                || source.disclosure() == DisclosurePolicy.PRIVATE || source.staleAt(now)
                || source.lastConfirmedAt() > now) return false;
        UUID root = origin(source);
        UUID id = stableId(listener, source.key(), KnowledgeSourceKind.TESTIMONY, root);
        if (beliefs.values().stream().anyMatch(belief -> listener.equals(belief.knowerId())
                && belief.key().equals(source.key()) && !relays.containsKey(belief.id())
                && origin(belief).equals(root))) return false;
        BeliefRecord previous = beliefs.get(id);
        if (previous != null && previous.revision() >= source.revision()) return false;
        if (previous != null) superseded.add(previous);
        BeliefRecord retelling = new BeliefRecord(id, listener, source.key(), source.displayValue(),
                source.precision(), Math.min(0.65, source.confidence()), KnowledgeSourceKind.TESTIMONY,
                "当面转述", List.of(root, source.id()), previous == null ? now : previous.learnedAt(),
                source.lastConfirmedAt(), source.staleAfter(), source.disclosure(), source.revision());
        beliefs.put(id, retelling);
        relays.put(id, new Relay(root, source.id(), isCorrection(source.id())));
        setDirty();
        return true;
    }

    private UUID origin(BeliefRecord belief) {
        Relay relay = relays.get(belief.id());
        if (relay != null) return relay.root();
        if (!belief.provenanceChain().isEmpty()) {
            UUID source = belief.provenanceChain().getFirst();
            if (belief.source() == KnowledgeSourceKind.TESTIMONY) {
                return stableId(source, belief.key(), KnowledgeSourceKind.OBSERVATION, null);
            }
            if (belief.source() == KnowledgeSourceKind.DOCUMENT || belief.source() == KnowledgeSourceKind.SELF_REPORT) {
                return stableId(source, belief.key(), belief.source(), null);
            }
        }
        return belief.id();
    }

    private record Relay(UUID root, UUID predecessor, boolean corrected) {}

    public List<BeliefRecord> beliefsAbout(UUID knowerId, UUID subjectId) {
        return beliefs.values().stream().filter(value -> value.knowerId().equals(knowerId)
                        && value.key().subjectId().equals(subjectId))
                .sorted(Comparator.comparingLong(BeliefRecord::lastConfirmedAt).reversed()).toList();
    }

    public BeliefRecord observe(UUID knowerId, FactKey key, String value, PrecisionBand precision,
                                double confidence, String sourceLabel, long gameTime,
                                long validForTicks, DisclosurePolicy disclosure) {
        return learn(knowerId, key, value, precision, confidence, KnowledgeSourceKind.OBSERVATION,
                sourceLabel, List.of(), gameTime, validForTicks, disclosure);
    }

    public BeliefRecord selfReport(UUID knowerId, UUID speakerId, FactKey key, String value,
                                   PrecisionBand precision, double confidence, long gameTime,
                                   long validForTicks, DisclosurePolicy disclosure) {
        return learn(knowerId, key, value, precision, confidence, KnowledgeSourceKind.SELF_REPORT,
                "当事人自述", List.of(speakerId), gameTime, validForTicks, disclosure);
    }

    public BeliefRecord testimony(UUID knowerId, UUID witnessId, FactKey key, String value,
                                  PrecisionBand precision, double confidence, long gameTime,
                                  long validForTicks, DisclosurePolicy disclosure) {
        return learn(knowerId, key, value, precision, confidence, KnowledgeSourceKind.TESTIMONY,
                "他人证词", List.of(witnessId), gameTime, validForTicks, disclosure);
    }

    public BeliefRecord document(UUID knowerId, UUID documentId, FactKey key, String value,
                                 PrecisionBand precision, double confidence, long gameTime,
                                 long validForTicks, DisclosurePolicy disclosure) {
        return learn(knowerId, key, value, precision, confidence, KnowledgeSourceKind.DOCUMENT,
                "文书记录", List.of(documentId), gameTime, validForTicks, disclosure);
    }

    public BeliefRecord heardDocument(UUID listener, UUID reader, UUID document, FactKey key, String value,
                                      double confidence, long now, DisclosurePolicy disclosure) {
        return learn(listener, key, value, PrecisionBand.CATEGORY, Math.min(0.85, confidence),
                KnowledgeSourceKind.TESTIMONY, "听人朗读文书", List.of(document, reader), now, 0, disclosure);
    }

    private BeliefRecord learn(UUID knowerId, FactKey key, String value, PrecisionBand precision,
                               double confidence, KnowledgeSourceKind source, String sourceLabel,
                               List<UUID> provenance, long gameTime, long validForTicks,
                               DisclosurePolicy disclosure) {
        UUID id = stableId(knowerId, key, source, provenance.isEmpty() ? null : provenance.getFirst());
        Long staleAfter = validForTicks <= 0L ? null : gameTime + validForTicks;
        BeliefRecord existing = beliefs.get(id);
        BeliefRecord updated = existing == null
                ? new BeliefRecord(id, knowerId, key, value, precision, confidence, source,
                sourceLabel, provenance, gameTime, gameTime, staleAfter, disclosure, 0L)
                : existing.reconfirmed(value, precision, confidence, gameTime, staleAfter);
        beliefs.put(id, updated);
        setDirty();
        return updated;
    }

    private static UUID stableId(UUID knowerId, FactKey key, KnowledgeSourceKind source,
                                 @Nullable UUID origin) {
        String material = knowerId + ":" + key.subjectId() + ':' + key.predicate() + ':'
                + key.qualifier() + ':' + source + ':' + (origin == null ? "direct" : origin);
        return UUID.nameUUIDFromBytes(("sagadyssey:belief:" + material)
                .getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        beliefs.values().forEach(value -> list.add(value.save()));
        tag.put("Beliefs", list);
        ListTag relayTags = new ListTag();
        relays.forEach((id, relay) -> {
            CompoundTag entry = new CompoundTag();
            entry.store("Id", UUIDUtil.CODEC, id);
            entry.store("Root", UUIDUtil.CODEC, relay.root());
            entry.store("Predecessor", UUIDUtil.CODEC, relay.predecessor());
            entry.putBoolean("Corrected", relay.corrected());
            relayTags.add(entry);
        });
        tag.put("Relays", relayTags);
        ListTag old = new ListTag();
        superseded.forEach(belief -> old.add(belief.save()));
        tag.put("Superseded", old);
        return tag;
    }

    private static KnowledgeStateData load(CompoundTag tag, HolderLookup.Provider registries) {
        KnowledgeStateData data = new KnowledgeStateData();
        ListTag list = MinecraftApi.listOfType(tag, "Beliefs", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            try {
                BeliefRecord belief = BeliefRecord.load(list.getCompoundOrEmpty(index));
                data.beliefs.put(belief.id(), belief);
            } catch (RuntimeException ignored) { }
        }
        for (Tag value : MinecraftApi.listOfType(tag, "Relays", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            UUID id = entry.read("Id", UUIDUtil.CODEC).orElseThrow();
            if (data.beliefs.containsKey(id)) {
                data.relays.put(id, new Relay(entry.read("Root", UUIDUtil.CODEC).orElseThrow(),
                        entry.read("Predecessor", UUIDUtil.CODEC).orElseThrow(),
                        entry.getBooleanOr("Corrected", false)));
            }
        }
        for (Tag value : MinecraftApi.listOfType(tag, "Superseded", Tag.TAG_COMPOUND)) {
            data.superseded.add(BeliefRecord.load((CompoundTag) value));
        }
        return data;
    }
}
