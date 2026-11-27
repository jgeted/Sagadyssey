package com.jgeted.sagadyssey.social.language;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Character abilities are independent of the player's chosen interface language. */
public final class SocialLanguageData extends NbtSavedData {
    private static final String NAME = "sagadyssey_social_languages";
    private static final Factory<SocialLanguageData> FACTORY =
            new Factory<>(SocialLanguageData::new, SocialLanguageData::load);
    private static final Skills LEGACY_LOCAL = new Skills(3, 3, 2, 2);
    private static final Skills UNLEARNED = new Skills(0, 0, 0, 0);
    private final Map<UUID, EnumMap<Language, Skills>> skills = new HashMap<>();
    private final Set<UUID> readingLessons = new HashSet<>();

    public enum Language { VERNACULAR, ANGLO_NORMAN, LATIN }

    public record Skills(int listening, int speaking, int reading, int writing) {
        public Skills {
            for (int value : new int[]{listening, speaking, reading, writing}) {
                if (value < 0 || value > 3) throw new IllegalArgumentException("Language skill must be between zero and three");
            }
        }

        public boolean reads() { return reading >= 2; }
        public boolean writes() { return writing >= 2; }
    }

    public static SocialLanguageData get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    public Skills forPerson(UUID person, Language language) {
        var profile = skills.get(person);
        Skills recorded = profile == null ? null : profile.get(language);
        if (recorded != null) return recorded;
        return language == Language.VERNACULAR ? LEGACY_LOCAL : UNLEARNED;
    }

    public void set(UUID person, Language language, Skills value) {
        skills.computeIfAbsent(person, ignored -> new EnumMap<>(Language.class)).put(language, value);
        setDirty();
    }

    public void initializeLocalResident(UUID person) {
        var profile = skills.computeIfAbsent(person, ignored -> new EnumMap<>(Language.class));
        if (profile.putIfAbsent(Language.VERNACULAR, new Skills(3, 3, 0, 0)) == null) setDirty();
    }

    public boolean canHear(UUID speaker, UUID listener, Language language) {
        return forPerson(speaker, language).speaking() >= 2 && forPerson(listener, language).listening() >= 2;
    }

    public boolean canConverse(UUID a, UUID b) {
        for (Language language : Language.values()) {
            if (canHear(a, b, language) && canHear(b, a, language)) return true;
        }
        return false;
    }

    public void completeReadingLesson(UUID activity, UUID student, Language language) {
        Skills current = forPerson(student, language);
        if (current.reads()) return;
        UUID receipt = com.jgeted.sagadyssey.worldsim.transfer.ContainerIds.named("reading:" + activity + ":" + student);
        if (readingLessons.add(receipt)) {
            set(student, language, new Skills(current.listening(), current.speaking(), current.reading() + 1,
                    current.writing()));
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag entries = new ListTag();
        skills.forEach((person, profile) -> profile.forEach((language, skill) -> {
            CompoundTag entry = new CompoundTag();
            entry.store("Person", UUIDUtil.CODEC, person);
            entry.putString("Language", language.name());
            entry.putInt("Listen", skill.listening());
            entry.putInt("Speak", skill.speaking());
            entry.putInt("Read", skill.reading());
            entry.putInt("Write", skill.writing());
            entries.add(entry);
        }));
        tag.put("Skills", entries);
        ListTag lessons = new ListTag();
        readingLessons.forEach(receipt -> {
            CompoundTag entry = new CompoundTag();
            entry.store("Receipt", UUIDUtil.CODEC, receipt);
            lessons.add(entry);
        });
        tag.put("ReadingLessons", lessons);
        return tag;
    }

    private static SocialLanguageData load(CompoundTag tag, HolderLookup.Provider registries) {
        SocialLanguageData data = new SocialLanguageData();
        for (Tag value : MinecraftApi.listOfType(tag, "Skills", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            UUID person = entry.read("Person", UUIDUtil.CODEC).orElseThrow();
            var language = Language.valueOf(entry.getStringOr("Language", ""));
            var skill = new Skills(entry.getIntOr("Listen", 0), entry.getIntOr("Speak", 0),
                    entry.getIntOr("Read", 0), entry.getIntOr("Write", 0));
            data.skills.computeIfAbsent(person, ignored -> new EnumMap<>(Language.class)).put(language, skill);
        }
        for (Tag value : MinecraftApi.listOfType(tag, "ReadingLessons", Tag.TAG_COMPOUND)) {
            data.readingLessons.add(((CompoundTag) value).read("Receipt", UUIDUtil.CODEC).orElseThrow());
        }
        return data;
    }
}
