package com.jgeted.sagadyssey.social.guild;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.npc.brain.execution.NpcBrainRuntime;
import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkRoutes;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.industry.workshop.WorkshopTask;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.InstitutionKind;
import com.jgeted.sagadyssey.social.institution.InstitutionMembership;
import com.jgeted.sagadyssey.social.institution.InstitutionRecord;
import com.jgeted.sagadyssey.social.institution.InstitutionService;
import com.jgeted.sagadyssey.social.institution.MembershipRank;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcMemoryRecord;
import com.jgeted.sagadyssey.social.production.*;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.politics.PoliticalStateData;
import com.jgeted.sagadyssey.social.settlement.SettlementRecord;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class GuildTrainingService {
    private GuildTrainingService() {}

    public static InstitutionRecord found(ServerPlayer player, UUID settlementId, BlockPos treasury, String name) {
        var server = player.level().getServer();
        var settlement = SettlementRegistryData.get(server).byId(settlementId);
        UUID founder = ReligionService.currentCharacter(player);
        if (founder == null || !inSettlement(player, settlement)
                || !PoliticalStateData.get(server).canGrantTitle(settlement.factionId(), settlementId, founder)
                || !ReligionService.interacting(player, treasury)
                || !within(settlement, treasury)
                || !(player.level().getBlockEntity(treasury) instanceof BarrelBlockEntity barrel) || !barrel.isEmpty()) {
            throw new IllegalStateException("由本地合法领主当面登记行会，须有本聚落内可用的空木桶作为财库");
        }
        UUID store = ProductionContainerIds.resolve(server, settlement.dimension(), treasury);
        var rights = RightsStateData.get(server);
        if (rights.context(store) != null) throw new IllegalStateException("该木桶已有产权或仓储登记");
        return InstitutionService.establish(InstitutionData.get(server), rights, UUID.randomUUID(), name,
                InstitutionKind.CRAFT_GUILD, settlementId, store, SubjectRef.character(founder),
                Set.of(OfficeAuthority.APPOINT_OFFICER, OfficeAuthority.CERTIFY_CRAFT, OfficeAuthority.MANAGE_TREASURY,
                        OfficeAuthority.ASSESS_DUES, OfficeAuthority.COLLECT_LEVY),
                player.level().getGameTime(), "本地登记的工艺行会");
    }

    public static void enrollApprentice(ServerPlayer officer, UUID guildId, NpcBase apprentice) {
        var server = officer.level().getServer();
        var certifier = requireLocalOfficer(officer, guildId, apprentice);
        craft(apprentice);
        UUID candidate = apprentice.getCharacterId();
        if (!SocialLanguageData.get(server).canConverse(certifier.id(), candidate))
            throw new IllegalStateException("需要能当面说明行会学徒安排");
        var data = InstitutionData.get(server);
        var student = SubjectRef.character(candidate);
        var previous = data.membership(guildId, student);
        if (previous != null && previous.rank() == MembershipRank.APPRENTICE) return;
        if (!data.addMembership(new InstitutionMembership(UUID.randomUUID(), guildId, student, MembershipRank.APPRENTICE,
                40, officer.level().getGameTime(), true, "待与师傅当面商议训练"))) {
            throw new IllegalStateException("已有其他有效会籍");
        }
    }

    public static CraftQualification recognizeMentor(ServerPlayer officer, UUID guildId, NpcBase artisan, UUID evidence) {
        var server = officer.level().getServer();
        var certifier = requireLocalOfficer(officer, guildId, artisan);
        var craft = craft(artisan);
        var maker = SubjectRef.character(artisan.getCharacterId());
        var order = order(server, evidence);
        var guild = InstitutionData.get(server).institution(guildId);
        var settlement = SettlementRegistryData.get(server).byId(guild.settlementId());
        if (order == null || !finishedBy(server, order, artisan.getCharacterId())
                || !settlement.dimension().equals(order.workstationDimension()) || !within(settlement, order.workstationPosition())
                || !settlement.dimension().equals(order.targetContainerDimension()) || !within(settlement, order.targetContainerPosition())
                || !matchesTrade(server, artisan, order)) {
            throw new IllegalStateException("须有本人在本地实际完成、可核对原工艺和成品的订单");
        }
        long now = officer.level().getGameTime();
        var institutions = InstitutionData.get(server);
        var guilds = GuildData.get(server);
        var existing = guilds.qualification(guildId, maker, craft, now);
        if (existing != null && existing.rank() != CraftRank.APPRENTICE) return existing;
        var membership = institutions.membership(guildId, maker);
        if (membership == null) {
            institutions.addMembership(new InstitutionMembership(UUID.randomUUID(), guildId, maker, MembershipRank.JOURNEYMAN,
                    50, now, true, "经本行会核验实际工艺成品"));
        } else if (membership.rank() == MembershipRank.APPRENTICE) {
            throw new IllegalStateException("本行会学徒须先完成正式培训和独立考核");
        }
        return GuildService.certify(institutions, guilds, guildId, certifier, maker, craft, CraftRank.JOURNEYMAN,
                List.of(evidence), now, 0, "本地实际工艺成品凭据");
    }

    private static SubjectRef requireLocalOfficer(ServerPlayer officer, UUID guildId, NpcBase artisan) {
        var server = officer.level().getServer();
        var institutions = InstitutionData.get(server);
        var guild = institutions.institution(guildId);
        UUID person = ReligionService.currentCharacter(officer);
        if (person == null || guild == null || guild.kind() != InstitutionKind.CRAFT_GUILD
                || !inSettlement(officer, SettlementRegistryData.get(server).byId(guild.settlementId()))
                || !near(officer, artisan) || !institutions.authority(SubjectRef.character(person), guildId,
                    OfficeAuthority.CERTIFY_CRAFT, officer.level().getGameTime()).allowed()) {
            throw new IllegalStateException("需要本地有权执事和在场工匠");
        }
        return SubjectRef.character(person);
    }

    private static boolean inSettlement(ServerPlayer player, SettlementRecord settlement) {
        return settlement != null && settlement.dimension().equals(player.level().dimension().identifier().toString())
                && within(settlement, player.blockPosition());
    }

    private static boolean within(SettlementRecord settlement, BlockPos position) {
        return position != null && position.distSqr(settlement.center()) <= (double) settlement.radius() * settlement.radius();
    }

    private static String craft(NpcBase artisan) {
        return switch (artisan.getProfession()) {
            case BLACKSMITH -> "sagadyssey:blacksmithing";
            case WORKER -> "sagadyssey:carpentry";
            default -> throw new IllegalArgumentException("本次培训需要铁匠或木工");
        };
    }

    private static boolean matchesTrade(MinecraftServer server, NpcBase artisan, ProductionOrder order) {
        if (artisan.getProfession() == NpcProfession.BLACKSMITH) {
            return Set.of("sagadyssey:iron_pickaxe", "sagadyssey:iron_axe", "sagadyssey:iron_hoe", "sagadyssey:shears",
                    "sagadyssey:test_iron_pickaxe").contains(order.recipeId());
        }
        return WorkshopTask.recognized(server, order) && !WorkshopTask.FISHING_ROD.equals(order.recipeId());
    }

    public static GuildTrainingData.Training propose(ServerPlayer certifier, UUID guildId, NpcBase mentor,
                                                      NpcBase student, UUID guided, UUID practice) {
        var server = certifier.level().getServer();
        var institutions = InstitutionData.get(server);
        var guild = institutions.institution(guildId);
        var actor = ReligionService.currentCharacter(certifier);
        long now = certifier.level().getGameTime();
        if (actor == null || guild == null || !guild.active() || guild.kind() != InstitutionKind.CRAFT_GUILD
                || !institutions.authority(SubjectRef.character(actor), guildId, OfficeAuthority.CERTIFY_CRAFT, now).allowed()
                || !near(certifier, mentor) || !near(certifier, student)
                || !NpcBrainRuntime.isPlanned(mentor) || !NpcBrainRuntime.isPlanned(student)
                || !SocialLanguageData.get(server).canConverse(mentor.getCharacterId(), student.getCharacterId()))
            throw new IllegalStateException("需要本地有权的行会执事和在场的两名工匠");
        String craft = craft(student);
        if (mentor.getProfession() != student.getProfession() || !qualified(server, guildId, craft,
                mentor.getCharacterId(), student.getCharacterId(), now))
            throw new IllegalStateException("须有同工种师傅资质和本行会学徒身份");
        var settlement = guild.settlementId() == null ? null : SettlementRegistryData.get(server).byId(guild.settlementId());
        var a = order(server, guided);
        var b = order(server, practice);
        if (!inSettlement(certifier, settlement)
                || !unstartedLocal(server, student, a, settlement.dimension(), settlement.center(), settlement.radius())
                || !unstartedLocal(server, student, b, settlement.dimension(), settlement.center(), settlement.radius())
                || !a.output().equals(b.output()) || !a.recipeId().equals(b.recipeId()))
            throw new IllegalStateException("须有本地两份尚未开工且产物相同的实际订单");
        var session = new GuildTrainingData.Training(UUID.randomUUID(), guildId, craft, mentor.getCharacterId(),
                student.getCharacterId(), guided, practice, now, now + 72_000, -1, 0);
        GuildTrainingData.get(server).propose(session);
        return session;
    }

    private static boolean near(ServerPlayer player, NpcBase npc) {
        return npc.isAlive() && player.level() == npc.level() && player.distanceToSqr(npc) <= 36
                && player.hasLineOfSight(npc);
    }

    private static boolean unstartedLocal(MinecraftServer server, NpcBase student, ProductionOrder order,
                                          String dimension, net.minecraft.core.BlockPos center, int radius) {
        return order != null && (order.status() == ProductionOrderStatus.OPEN || order.status() == ProductionOrderStatus.CLAIMED)
                && order.outputOwner().equals(SubjectRef.character(student.getCharacterId()))
                && (order.assignedWorkerId() == null || student.getCharacterId().equals(order.assignedWorkerId()))
                && order.workstationPosition() != null && dimension.equals(order.workstationDimension())
                && dimension.equals(order.targetContainerDimension())
                && order.workstationPosition().distSqr(center) <= (double) radius * radius
                && order.targetContainerPosition().distSqr(center) <= (double) radius * radius
                && ProductionLaborData.get(server).worked(order.id()) == 0
                && matchesTrade(server, student, order)
                && (student.getProfession() == NpcProfession.BLACKSMITH || WorkshopTask.trainingWorkshop(student, order));
    }

    private static boolean qualified(MinecraftServer server, UUID guild, String craft, UUID mentor, UUID student, long now) {
        var institutions = InstitutionData.get(server);
        var institution = institutions.institution(guild);
        if (institution == null || !institution.active() || institution.kind() != InstitutionKind.CRAFT_GUILD) return false;
        var apprenticeship = institutions.membership(guild, SubjectRef.character(student));
        var mentorMember = institutions.membership(guild, SubjectRef.character(mentor));
        var credential = GuildData.get(server).qualification(guild, SubjectRef.character(mentor), craft, now);
        return apprenticeship != null && apprenticeship.rank() == MembershipRank.APPRENTICE
                && mentorMember != null && credential != null && credential.rank() != CraftRank.APPRENTICE;
    }

    public static boolean pendingIntroduction(MinecraftServer server, UUID first, UUID second, long now) {
        var session = GuildTrainingData.get(server).forPerson(first, now);
        return session != null && !session.accepted() && pair(session, first, second);
    }

    public static boolean waitingForMeeting(MinecraftServer server, UUID person, long now) {
        var session = GuildTrainingData.get(server).forPerson(person, now);
        return session != null && !session.accepted();
    }

    public static boolean waitingForWork(NpcBase student, long now) {
        var session = GuildTrainingData.get(MinecraftApi.server(student)).forPerson(student.getCharacterId(), now);
        return session != null && session.accepted() && session.student().equals(student.getCharacterId());
    }

    public static boolean assignedTrainingOrder(NpcBase student, ProductionOrder order, long now) {
        var session = GuildTrainingData.get(MinecraftApi.server(student)).forOrder(order.id());
        return session != null && session.live(now) && session.accepted() && session.student().equals(student.getCharacterId());
    }

    public static void completedConversation(NpcBase first, NpcBase second, long now) {
        var server = MinecraftApi.server(first);
        var data = GuildTrainingData.get(server);
        var session = data.forPerson(first.getCharacterId(), now);
        if (session != null && !session.accepted() && pair(session, first.getCharacterId(), second.getCharacterId())
                && first.level() == second.level() && first.distanceToSqr(second) <= 16
                && first.hasLineOfSight(second) && second.hasLineOfSight(first)
                && matchesCraft(first, session.craft()) && matchesCraft(second, session.craft())
                && first.getTarget() == null && second.getTarget() == null
                && qualified(server, session.guild(), session.craft(), session.mentor(), session.student(), now)) {
            data.accept(session, now);
        }
    }

    private static boolean pair(GuildTrainingData.Training session, UUID first, UUID second) {
        return first.equals(session.mentor()) && second.equals(session.student())
                || first.equals(session.student()) && second.equals(session.mentor());
    }

    private static boolean matchesCraft(NpcBase npc, String craft) {
        return npc.getProfession() == ("sagadyssey:blacksmithing".equals(craft)
                ? NpcProfession.BLACKSMITH : NpcProfession.WORKER);
    }

    public static boolean mayDispatch(NpcBase candidate, ProductionOrder order, long now) {
        var server = MinecraftApi.server(candidate);
        var session = GuildTrainingData.get(server).forOrder(order.id());
        return session == null || !session.live(now)
                || session.student().equals(candidate.getCharacterId()) && matchesCraft(candidate, session.craft()) && session.accepted()
                    && (session.guided().equals(order.id()) || guidedComplete(server, session));
    }

    public static boolean mayWork(NpcBase worker, ProductionOrder order, long now) {
        if (!mayDispatch(worker, order, now)) return false;
        var server = MinecraftApi.server(worker);
        var session = GuildTrainingData.get(server).forOrder(order.id());
        if (session == null || !session.live(now)) return true;
        if (!qualified(server, session.guild(), session.craft(), session.mentor(), session.student(), now)) return false;
        if (!session.guided().equals(order.id())) return true;
        if (!(ReligionService.body(server, session.mentor()) instanceof NpcBase mentor)
                || mentor.level() != worker.level() || !mentor.isAlive() || mentor.isSleeping()
                || !matchesCraft(mentor, session.craft())
                || mentor.getCommand() != NpcCommand.WORK || mentor.getTarget() != null
                || mentor.distanceToSqr(worker) > 16 || !mentor.hasLineOfSight(worker)
                || !worker.hasLineOfSight(mentor) || !FieldworkRoutes.closeEnough(mentor, order.workstationPosition())
                || !SocialLanguageData.get(server).canConverse(session.mentor(), session.student())) return false;
        return NpcBrainRuntime.data(server).active(mentor.getUUID()).filter(plan ->
                plan.providerId().equals(GuildMentorTask.ID)
                        && session.id().toString().equals(plan.currentStep().params().get("training"))).isPresent();
    }

    /** Called after the production executor has checked mayWork for this tick. */
    public static int workTick(NpcBase npc, ProductionOrder order, int required, long now) {
        var server = MinecraftApi.server(npc);
        var session = GuildTrainingData.get(server).forOrder(order.id());
        var labor = ProductionLaborData.get(server);
        if (session != null && session.live(now) && session.accepted() && order.id().equals(session.guided())
                && session.student().equals(npc.getCharacterId())) {
            return labor.tick(order.id(), required, now, session.id(), session.coached());
        }
        return labor.tick(order.id(), required, now);
    }

    public static CraftQualification certify(ServerPlayer signer, UUID trainingId, NpcBase learner) {
        var server = signer.level().getServer();
        var session = GuildTrainingData.get(server).session(trainingId);
        long now = signer.level().getGameTime();
        if (session == null || !session.student().equals(learner.getCharacterId()))
            throw new IllegalStateException("须核对原学徒和培训安排");
        var issuer = requireLocalOfficer(signer, session.guild(), learner);
        var guilds = GuildData.get(server);
        var id = ContainerIds.named("guild-training-qualification:" + trainingId);
        var previous = guilds.qualificationById(id);
        if (previous != null) {
            recordGraduation(server, session, previous);
            return previous;
        }
        if (!session.accepted()
                || !qualified(server, session.guild(), session.craft(), session.mentor(), session.student(), now)
                || !guidedComplete(server, session) || !complete(server, session, order(server, session.practice())))
            throw new IllegalStateException("须核对实际在场教学、独立成品和本行会授权");
        var credential = new CraftQualification(id, session.guild(), SubjectRef.character(session.student()),
                session.craft(), CraftRank.JOURNEYMAN, List.of(session.id(), session.guided(), session.practice()),
                issuer, now, 0, false, "实际指导和独立制作凭据");
        guilds.addQualification(credential);
        recordGraduation(server, session, credential);
        return credential;
    }

    private static void recordGraduation(MinecraftServer server, GuildTrainingData.Training session,
                                         CraftQualification credential) {
        if (credential.rank() != CraftRank.JOURNEYMAN) return;
        var institutions = InstitutionData.get(server);
        var member = institutions.membership(session.guild(), credential.artisan());
        if (member != null && member.rank() == MembershipRank.APPRENTICE) {
            institutions.putMembership(new InstitutionMembership(member.id(), member.institutionId(), member.member(),
                    MembershipRank.JOURNEYMAN, member.standing(), member.joinedAt(), true, "完成行会独立制作考核"));
        }
        var life = NpcLifeData.get(server);
        var learner = life.record(session.student());
        long now = server.overworld().getGameTime();
        String type = "craft_training:" + session.id();
        if (learner != null && now < credential.issuedAt() + 72_000
                && learner.memories().stream().noneMatch(memory -> memory.type().equals(type))) {
            life.remember(session.student(), new NpcMemoryRecord(type, session.mentor(), "完成师傅指导和独立制作",
                    5, 20, credential.issuedAt(), credential.issuedAt() + 72_000), now);
        }
    }

    static boolean guidedComplete(MinecraftServer server, GuildTrainingData.Training session) {
        var guided = order(server, session.guided());
        return guided != null && ProductionLaborData.get(server).coached(guided.id(), session.id(), session.coached())
                == guided.requiredWorkTicks() && complete(server, session, guided);
    }

    static ProductionOrder order(MinecraftServer server, UUID id) {
        return ProductionOrderData.get(server).byId(id).orElse(null);
    }

    private static boolean complete(MinecraftServer server, GuildTrainingData.Training session, ProductionOrder order) {
        if (order == null || !finishedBy(server, order, session.student())) return false;
        var batch = ProductionBatchData.get(server).batch(order.batchId());
        return batch.startedAt() >= session.acceptedAt() && batch.finishedAt() < session.expiresAt();
    }

    private static boolean finishedBy(MinecraftServer server, ProductionOrder order, UUID worker) {
        if (order.status() != ProductionOrderStatus.COMPLETED || !worker.equals(order.assignedWorkerId())
                || ProductionLaborData.get(server).worked(order.id()) < order.requiredWorkTicks()) return false;
        var batch = ProductionBatchData.get(server).batch(order.batchId());
        return batch != null && batch.status() == ProductionBatchStatus.COMPLETED
                && batch.workerId().equals(worker) && batch.outputOwner().equals(order.outputOwner())
                && batch.containerId().equals(order.targetContainerId()) && batch.recipeId().equals(order.recipeId())
                && batch.requiredWorkTicks() == order.requiredWorkTicks() && batch.inputs().equals(order.inputs())
                && Objects.equals(batch.output(), order.output());
    }
}
