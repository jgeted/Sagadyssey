package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.household.HouseholdRole;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.UUID;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

final class IntestateGuardianship {
    private IntestateGuardianship() {}

    static boolean minor(MinecraftServer server, LivingEntity person, UUID character) {
        var home = HouseholdData.get(server).forMember(character);
        return person.isBaby() || home != null && home.roleOf(character) == HouseholdRole.MINOR_CHILD;
    }

    static boolean check(MinecraftServer server, LivingEntity heir, UUID heirId, ServerPlayer guide) {
        boolean minor = minor(server, heir, heirId);
        if (minor) requireGuardian(server, heir, heirId, guide);
        return minor;
    }

    static void requireGuardian(MinecraftServer server, LivingEntity heir, UUID heirId, ServerPlayer guide) {
        var home = HouseholdData.get(server).forMember(heirId);
        if (!(heir instanceof NpcBase) || guide == null || home == null)
            throw new IllegalStateException("未成年继承人须由同户成年户主陪同办理");
        UUID guardian = TestamentService.person(guide);
        var registered = CharacterRegistryData.get(server).byId(guardian);
        if (!home.headCharacterId().equals(guardian) || registered == null || !registered.alive()
                || minor(server, guide, guardian))
            throw new IllegalStateException("未成年继承人须由同户成年户主陪同办理");
    }

    static void requireAtStore(ServerLevel level, BlockPos position, LivingEntity heir, UUID heirId, CompoundTag entry) {
        if (!entry.getBooleanOr("MinorGuardian", false)) {
            if (minor(level.getServer(), heir, heirId))
                throw new IllegalStateException("未成年亲属的份额须先登记代办人");
            return;
        }
        var server = level.getServer();
        UUID guardian = id(entry, "Guide");
        UUID account = CharacterRegistryData.get(server).accountForCharacter(guardian);
        var guide = account != null && level.getPlayerByUUID(account) instanceof ServerPlayer player ? player : null;
        requireGuardian(server, heir, heirId, guide);
        if (!guardian.equals(TestamentService.person(guide)))
            throw new IllegalStateException("须由登记时的原人物到场");
        if (!ReligionService.interacting(guide, position) || guide.distanceToSqr(heir) > 16
                || !guide.hasLineOfSight(heir) || !heir.hasLineOfSight(guide)
                || !SocialLanguageData.get(server).canConverse(guardian, heirId))
            throw new IllegalStateException("登记代办人和未成年继承人须一起到原私仓");
    }

    static UUID initiator(CompoundTag confirmation, UUID heir) {
        return confirmation.getBooleanOr("MinorGuardian", false) ? id(confirmation, "Guide") : heir;
    }

    static boolean representationMatches(CompoundTag confirmation, UUID guide, boolean minor) {
        return minor == confirmation.getBooleanOr("MinorGuardian", false)
                && confirmation.read("Guide", UUIDUtil.CODEC).filter(guide::equals).isPresent();
    }

    static void validate(CompoundTag confirmation, UUID heir) {
        if (confirmation.getBooleanOr("MinorGuardian", false) && id(confirmation, "Guide").equals(heir))
            throw new IllegalArgumentException("invalid minor estate guardian");
    }
}
