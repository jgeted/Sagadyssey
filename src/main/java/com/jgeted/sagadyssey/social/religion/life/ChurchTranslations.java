package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData.Language;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

final class ChurchTranslations {
    private ChurchTranslations() {}

    record Text(String title, String body) {
        Text {
            if (title.isBlank() || title.length() > 32 || body.isBlank() || body.length() > 4096)
                throw new IllegalArgumentException("请提供有效的译文标题和正文");
        }
    }

    record Key(UUID document, Language language) {}

    record Translation(Key key, UUID author, long authoredAt, Text text) {
        Translation {
            if (authoredAt < 0) throw new IllegalArgumentException("invalid translation date");
        }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.store("Document", UUIDUtil.CODEC, key.document());
            tag.putString("Language", key.language().name());
            tag.store("Author", UUIDUtil.CODEC, author);
            tag.putLong("Time", authoredAt);
            tag.putString("Title", text.title());
            tag.putString("Body", text.body());
            return tag;
        }

        static Translation load(CompoundTag tag) {
            var key = new Key(ChurchLifeData.uuid(tag, "Document"), Language.valueOf(tag.getStringOr("Language", "")));
            return new Translation(key, ChurchLifeData.uuid(tag, "Author"), tag.getLongOr("Time", -1),
                    new Text(tag.getStringOr("Title", ""), tag.getStringOr("Body", "")));
        }
    }

    static void register(ServerPlayer writer, UUID document, Language into, Text text) {
        var server = writer.level().getServer();
        var data = ChurchLifeData.get(server);
        var original = data.record(document);
        var temple = ReligionData.get(server).temple(original.temple());
        var author = ReligionService.currentCharacter(writer);
        var place = original.physical() == null ? temple.counter() : temple.treasury().position();
        long now = server.overworld().getGameTime();
        if (author == null || writer.isSpectator() || writer.isSleeping()
                || !ChurchLifeService.present(writer, temple, place) || !ChurchLifeService.physicalPresent(server, original)
                || !ChurchLifeService.canRead(server, original, author)
                || !SocialLanguageData.get(server).forPerson(author, into).writes()
                || !InstitutionData.get(server).authority(SubjectRef.character(author), temple.id(),
                        OfficeAuthority.MANAGE_LIBRARY, now).allowed())
            throw new IllegalStateException("译者须到原文书旁，具有书库权限，能读原文并用目标语言书写");
        data.putTranslation(new Translation(new Key(document, into), author, now, text));
    }

    static Text resolve(MinecraftServer server, ChurchRecord document, Language spoken) {
        if (document.language() == spoken) return new Text(document.title(), document.text());
        var data = ChurchLifeData.get(server);
        var translation = data.translation(document.id(), spoken);
        if (translation == null)
            throw new IllegalStateException("这份文书还没有所选语言的译文，请选原文语言或请有权的书记登记译文");
        return translation.text();
    }
}
