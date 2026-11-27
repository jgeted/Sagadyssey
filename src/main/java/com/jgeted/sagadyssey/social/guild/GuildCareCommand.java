package com.jgeted.sagadyssey.social.guild;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.combat.InjuryData;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.InstitutionKind;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.life.ChurchActivity;
import com.jgeted.sagadyssey.social.religion.life.ChurchLifeData;
import com.jgeted.sagadyssey.social.religion.life.ChurchLifeService;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.UUID;

/** Guild members can arrange local care through the existing consent and visit scheduler. */
@EventBusSubscriber(modid = "sagadyssey")
public final class GuildCareCommand {
    private GuildCareCommand() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        var patient = Commands.argument("patient", EntityArgument.entity()).executes(context -> {
            var actor = context.getSource().getPlayerOrException();
            try {
                if (!(EntityArgument.getEntity(context, "patient") instanceof LivingEntity living))
                    throw new IllegalArgumentException("需要实际在场的病患");
                var visit = request(actor, UUID.fromString(StringArgumentType.getString(context, "guild")),
                        UUID.fromString(StringArgumentType.getString(context, "temple")), living);
                context.getSource().sendSuccess(() -> Component.literal("探访安排 " + visit.id()
                        + "。本人可用 /saga church join " + visit.id() + " 同意，探访须实际到场。"), false);
                return 1;
            } catch (IllegalArgumentException | IllegalStateException error) {
                context.getSource().sendFailure(Component.literal(error.getMessage()));
                return 0;
            }
        });
        var visit = Commands.literal("care").then(Commands.argument("guild", StringArgumentType.word())
                .then(Commands.argument("temple", StringArgumentType.word()).then(patient)));
        event.getDispatcher().register(Commands.literal("saga").then(Commands.literal("guild").then(visit)));
    }

    public static ChurchActivity request(ServerPlayer organizer, UUID guildId, UUID chapelId, LivingEntity patient) {
        var server = organizer.level().getServer();
        var person = ReligionService.currentCharacter(organizer);
        var target = ReligionService.currentCharacter(patient);
        var institutions = InstitutionData.get(server);
        var guild = institutions.institution(guildId);
        var chapel = institutions.institution(chapelId);
        var temple = ReligionData.get(server).temples().stream()
                .filter(value -> value.id().equals(chapelId)).findFirst().orElse(null);
        if (person == null || target == null || guild == null || chapel == null || !guild.active()
                || !chapel.active() || chapel.kind() != InstitutionKind.TEMPLE
                || guild.kind() != InstitutionKind.CRAFT_GUILD || guild.settlementId() == null
                || !guild.settlementId().equals(chapel.settlementId()) || temple == null
                || organizer.level() != patient.level() || organizer.distanceToSqr(patient) > 36
                || !organizer.hasLineOfSight(patient) || !ReligionService.near(organizer, temple)
                || !ReligionService.near(patient, temple)
                || institutions.membership(guildId, SubjectRef.character(person)) == null
                || institutions.membership(guildId, SubjectRef.character(target)) == null) {
            throw new IllegalStateException("需要同一行会的成员和本地教区，双方须在场");
        }
        long now = organizer.level().getGameTime();
        var condition = InjuryData.get(server).triage(target, now);
        if (patient.getHealth() > patient.getMaxHealth() * .65 && condition.activeWounds() == 0)
            throw new IllegalStateException("目前无可核实的伤病探访需求");
        var id = ContainerIds.named("guild-care:" + guildId + ":" + chapelId + ":" + target + ":" + now / 24_000);
        var data = ChurchLifeData.get(server);
        var existing = data.activities().stream().filter(activity -> activity.id().equals(id)).findFirst().orElse(null);
        if (existing != null) return existing;
        var visit = ChurchLifeService.schedule(server, id, temple, ChurchActivity.Kind.VISIT,
                patient.blockPosition(), target, null, List.of(target), 1, now, now + 1_200, 60);
        if (organizer == patient || acceptsVisit(organizer, person, patient, target, condition.incapacitated())) {
            visit = ChurchLifeService.consent(server, id, patient);
        }
        return visit;
    }

    private static boolean acceptsVisit(ServerPlayer organizer, UUID person, LivingEntity patient, UUID target,
                                        boolean incapacitated) {
        if (!(patient instanceof NpcBase npc) || incapacitated || npc.isSleeping() || npc.getTarget() != null
                || !npc.hasLineOfSight(organizer)) return false;
        var server = organizer.level().getServer();
        var life = NpcLifeData.get(server).record(target);
        return life != null && life.relations().stream().anyMatch(relation -> relation.otherCharacterId().equals(person)
                && relation.strength() >= 10) && SocialLanguageData.get(server).canConverse(person, target);
    }
}
