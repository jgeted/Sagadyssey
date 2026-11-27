package com.jgeted.sagadyssey.social.guild;

import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Training agreements and consent. The production ledger owns supervised labor receipts. */
public final class GuildTrainingData extends NbtSavedData {
    private static final String NAME = "sagadyssey_guild_training";
    private static final Factory<GuildTrainingData> FACTORY =
            new Factory<>(GuildTrainingData::new, GuildTrainingData::load);
    private final Map<UUID, Training> sessions = new LinkedHashMap<>();
    private final Map<UUID, UUID> byOrder = new LinkedHashMap<>();
    private final Map<UUID, UUID> byPerson = new LinkedHashMap<>();

    public record Training(UUID id, UUID guild, String craft, UUID mentor, UUID student, UUID guided,
                           UUID practice, long proposedAt, long expiresAt, long acceptedAt, int coached) {
        public Training {
            if (id == null || guild == null || mentor == null || student == null || guided == null || practice == null
                    || mentor.equals(student) || guided.equals(practice)
                    || !("sagadyssey:blacksmithing".equals(craft) || "sagadyssey:carpentry".equals(craft))
                    || proposedAt < 0 || expiresAt <= proposedAt || acceptedAt < -1
                    || acceptedAt >= 0 && (acceptedAt < proposedAt || acceptedAt >= expiresAt)
                    || coached < 0 || coached > 72_000 || acceptedAt == -1 && coached != 0)
                throw new IllegalArgumentException("invalid training record");
        }

        boolean live(long now) { return now >= proposedAt && now < expiresAt; }
        boolean accepted() { return acceptedAt >= 0; }

        Training accept(long now) {
            if (accepted() || !live(now)) throw new IllegalStateException("培训预约已失效");
            return new Training(id, guild, craft, mentor, student, guided, practice, proposedAt, expiresAt, now, coached);
        }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.store("Id", UUIDUtil.CODEC, id);
            tag.store("Guild", UUIDUtil.CODEC, guild);
            tag.putString("Craft", craft);
            tag.store("Mentor", UUIDUtil.CODEC, mentor);
            tag.store("Student", UUIDUtil.CODEC, student);
            tag.store("Guided", UUIDUtil.CODEC, guided);
            tag.store("Practice", UUIDUtil.CODEC, practice);
            tag.putLong("Proposed", proposedAt);
            tag.putLong("Expires", expiresAt);
            tag.putLong("Accepted", acceptedAt);
            tag.putInt("Coached", coached);
            return tag;
        }

        static Training load(CompoundTag tag) {
            return new Training(id(tag, "Id"), id(tag, "Guild"), tag.getStringOr("Craft", ""),
                    id(tag, "Mentor"), id(tag, "Student"), id(tag, "Guided"), id(tag, "Practice"),
                    tag.getLongOr("Proposed", -1), tag.getLongOr("Expires", -1),
                    tag.getLongOr("Accepted", -2), tag.getIntOr("Coached", -1));
        }

        private static UUID id(CompoundTag tag, String field) {
            return tag.read(field, UUIDUtil.CODEC).orElseThrow();
        }
    }

    static GuildTrainingData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    public Training session(UUID id) { return sessions.get(id); }
    Training forOrder(UUID order) { return sessions.get(byOrder.get(order)); }

    Training forPerson(UUID person, long now) {
        var session = sessions.get(byPerson.get(person));
        return session != null && session.live(now) ? session : null;
    }

    void propose(Training session) {
        if (sessions.size() >= 4096 || forOrder(session.guided()) != null || forOrder(session.practice()) != null
                || forPerson(session.mentor(), session.proposedAt()) != null
                || forPerson(session.student(), session.proposedAt()) != null)
            throw new IllegalStateException("工匠、学徒或订单已有培训安排");
        loadSession(session);
        setDirty();
    }

    void accept(Training session, long now) {
        if (!session.equals(sessions.get(session.id()))) throw new IllegalStateException("培训预约已变化");
        sessions.put(session.id(), session.accept(now));
        setDirty();
    }

    private void loadSession(Training session) {
        if (sessions.putIfAbsent(session.id(), session) != null
                || byOrder.putIfAbsent(session.guided(), session.id()) != null
                || byOrder.putIfAbsent(session.practice(), session.id()) != null)
            throw new IllegalArgumentException("duplicate guild training record");
        index(session.mentor(), session);
        index(session.student(), session);
    }

    private void index(UUID person, Training session) {
        var prior = sessions.get(byPerson.get(person));
        if (prior == null || prior.proposedAt() < session.proposedAt()) byPerson.put(person, session.id());
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var entries = new ListTag();
        sessions.values().forEach(session -> entries.add(session.save()));
        tag.putInt("Schema", 1);
        tag.put("Training", entries);
        return tag;
    }

    private static GuildTrainingData load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getIntOr("Schema", 0) != 1) throw new IllegalArgumentException("unknown training schema");
        var data = new GuildTrainingData();
        var entries = PersistentDataAccess.compounds(tag, "Training");
        if (entries.size() > 4096) throw new IllegalArgumentException("guild training ledger full");
        for (int i = 0; i < entries.size(); i++) data.loadSession(Training.load(entries.getCompoundOrEmpty(i)));
        return data;
    }
}
