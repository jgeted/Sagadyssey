package com.jgeted.sagadyssey.npc.identity;

import com.jgeted.sagadyssey.knowledge.BeliefRecord;
import com.jgeted.sagadyssey.knowledge.KnowledgeSourceKind;
import com.jgeted.sagadyssey.knowledge.KnowledgeStateData;
import com.jgeted.sagadyssey.knowledge.LocalNewsService;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.profession.NpcProfession;
import com.jgeted.sagadyssey.social.character.CharacterRegistry;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.life.NpcLifeData;
import com.jgeted.sagadyssey.social.life.NpcLifeRecord;
import com.jgeted.sagadyssey.social.life.NpcSchedulePlanner;
import com.jgeted.sagadyssey.social.production.ProductionOrderData;
import com.jgeted.sagadyssey.social.settlement.SettlementRegistryData;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;

/** 统一生成可本地化的身份语气文本，避免把台词硬编码在界面或网络处理器中。 */
public final class NpcDialogue {
    private NpcDialogue() { }

    public static Component line(NpcBase npc, NpcDialogueContext context, ServerPlayer player) {
        UUID listener = CharacterRegistry.currentId(player);
        if (!player.isAlive() || listener == null) {
            return text("unavailable");
        }
        String key = "dialogue.sagadyssey.identity."
                + npc.getSocialStatus().id() + "." + context.id();
        MutableComponent speech = Component.literal("<" + npc.getNpcName() + "> ");
        if (context == NpcDialogueContext.GREETING) {
            speech.append(NpcIdentityRelations.addressPrefix(npc, player));
        }
        if (context == NpcDialogueContext.CONVERSATION) {
            if (!com.jgeted.sagadyssey.social.language.SocialLanguageData.get(player.level().getServer())
                    .canConverse(listener, npc.getCharacterId())) return text("language_barrier");
            Component busy = busyLine(npc);
            return speech.append(busy == null ? work(npc).line() : busy).withStyle(ChatFormatting.GRAY);
        }
        return speech.append(Component.translatable(key)).withStyle(ChatFormatting.GRAY);
    }

    static Component text(String key, Object... arguments) {
        return Component.translatable("dialogue.sagadyssey.social." + key, arguments);
    }

    static @Nullable Component busyLine(NpcBase npc) {
        if (npc.isSleeping()) return text("sleeping");
        if (npc.getTarget() != null && npc.getTarget().isAlive()) return text("danger");
        return null;
    }

    static Answer work(NpcBase npc) {
        if (npc.getProfession() == NpcProfession.TRADER && npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var customs = com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.get(level.getServer())
                    .forSettlement(npc.getHomeSettlementId());
            if (customs != null) {
                String key = customs.marketOpen(level.getGameTime(), level.getDayTime()) ? "market.open" : "market.closed";
                return new Answer(text(key, customs.marketDay() + 1), KnowledgeSourceKind.SELF_REPORT);
            }
        }
        String key = switch (npc.getLogisticsStage()) {
            case 1 -> "work.pickup";
            case 2 -> "work.delivery";
            case 3 -> "work.escort";
            default -> "work." + npc.getProfession().name().toLowerCase(Locale.ROOT);
        };
        if (npc.getLogisticsStage() == 0 && npc.getProfession() == NpcProfession.BLACKSMITH
                && npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var order = ProductionOrderData.get(level.getServer()).assignedTo(npc.getCharacterId()).stream()
                    .findFirst().orElse(null);
            if (order != null) {
                key = order.blocker() == null ? "work.order"
                        : "MISSING_INPUT".equals(order.blocker().code()) ? "work.missing_material"
                        : "work.order_delayed";
            }
        }
        return new Answer(text(key), npc.getProfession() == NpcProfession.NONE
                && npc.getLogisticsStage() == 0 ? null : KnowledgeSourceKind.SELF_REPORT);
    }

    static Answer workReason(NpcBase npc) {
        String key = null;
        if (npc.getLogisticsStage() > 0) {
            key = "work.reason.custody";
        } else if (npc.level() instanceof net.minecraft.server.level.ServerLevel level) {
            var contract = NpcLifeData.get(level.getServer()).contract(npc.getCharacterId());
            var order = npc.getProfession() == NpcProfession.BLACKSMITH
                    ? ProductionOrderData.get(level.getServer()).assignedTo(npc.getCharacterId()).stream()
                        .findFirst().orElse(null) : null;
            var pact = com.jgeted.sagadyssey.social.service.ServiceRelationshipData.get(level.getServer())
                    .currentLabor(npc.getCharacterId());
            if (order != null && order.blocker() != null && "MISSING_INPUT".equals(order.blocker().code())) {
                key = "work.reason.material";
            } else if (order != null && order.blocker() != null && "GUIDANCE_REQUIRED".equals(order.blocker().code())) {
                key = "work.reason.guidance";
            } else if (order != null) {
                key = "work.reason.order";
            } else if (pact != null && pact.stage() == com.jgeted.sagadyssey.social.service.NeighborLabor.Stage.ACTIVE
                    && level.getGameTime() < pact.expiresAt() && !pact.forWorker(npc.getCharacterId()).done()) {
                key = "work.reason.neighbor";
            } else if (contract != null && contract.status().ongoing() && contract.morningOnly()) {
                key = "work.reason.care";
            } else if (!NpcSchedulePlanner.allowsWork(npc)) {
                key = "work.reason.shift";
            }
        }
        return key == null ? new Answer(text("work.reason.unknown"), null)
                : new Answer(text(key), KnowledgeSourceKind.SELF_REPORT);
    }

    static Answer localAffairs(UUID listener, NpcBase npc) {
        if (npc.level() instanceof net.minecraft.server.level.ServerLevel here) {
            var debtor = com.jgeted.sagadyssey.worldsim.rights.SubjectRef.character(listener);
            var officer = com.jgeted.sagadyssey.worldsim.rights.SubjectRef.character(npc.getCharacterId());
            if (npc.getProfession() == NpcProfession.BLACKSMITH) {
                var orders = ProductionOrderData.get(here.getServer());
                var agreed = orders.ordersForWorker(npc.getCharacterId()).stream()
                        .filter(order -> order.issuer().equals(debtor) && order.outputOwner().equals(debtor)
                                && orders.pickup(order.id()) != null).findFirst().orElse(null);
                if (agreed != null) {
                    var pickup = orders.pickup(agreed.id());
                    long day = here.getGameTime() / 24_000;
                    var status = agreed.status();
                    if (status == com.jgeted.sagadyssey.social.production.ProductionOrderStatus.CANCELLED
                            || status == com.jgeted.sagadyssey.social.production.ProductionOrderStatus.FAILED)
                        return new Answer(text("local.pickup_ended"), KnowledgeSourceKind.SELF_REPORT);
                    if (day > pickup.gameDay())
                        return new Answer(text("local.pickup_missed"), KnowledgeSourceKind.SELF_REPORT);
                    return new Answer(text(status == com.jgeted.sagadyssey.social.production.ProductionOrderStatus.COMPLETED
                            ? "local.pickup_finished" : "local.pickup_date", pickup.marketDay()), KnowledgeSourceKind.SELF_REPORT);
                }
            }
            if (npc.getProfession() == NpcProfession.TRADER) {
                var credit = com.jgeted.sagadyssey.social.credit.CreditLedgerData.get(here.getServer())
                        .agreements().stream().filter(agreement -> agreement.debtor().equals(debtor)
                                && agreement.creditor().equals(officer) && agreement.status().payable()
                                && agreement.purpose() == com.jgeted.sagadyssey.social.credit.CreditPurpose.TRADE_PURCHASE)
                        .max(Comparator.comparingLong(com.jgeted.sagadyssey.social.credit.CreditAgreement::issuedAt))
                        .orElse(null);
                if (credit != null) return new Answer(text(credit.guarantees().isEmpty()
                        ? "local.credit" : "local.guaranteed_credit"), KnowledgeSourceKind.DOCUMENT);
            }
            var institutions = com.jgeted.sagadyssey.social.institution.InstitutionData.get(here.getServer());
            var scope = com.jgeted.sagadyssey.social.institution.OfficeAuthority.ASSESS_DUES;
            var offices = institutions.officesHeldBy(officer, here.getGameTime());
            if (offices.stream().anyMatch(office -> office.authorities().contains(scope))) {
                var ledger = com.jgeted.sagadyssey.social.governance.GovernanceLedgerData.get(here.getServer());
                var dues = ledger.obligationsOf(debtor, here.getGameTime()).stream()
                        .filter(assessment -> assessment.type() == com.jgeted.sagadyssey.social.governance.LevyType.GUILD_DUES
                                && assessment.status().payable()
                                && institutions.membership(assessment.institutionId(), debtor) != null
                                && institutions.authority(officer, assessment.institutionId(), scope, here.getGameTime()).allowed())
                        .findFirst().orElse(null);
                if (dues != null) {
                    String key = ledger.deferral(dues.id()) == null ? "local.dues" : "local.dues_followup";
                    return new Answer(text(key), KnowledgeSourceKind.DOCUMENT);
                }
            }
        }
        if (!(npc.level() instanceof net.minecraft.server.level.ServerLevel level) || npc.getHomeSettlementId() == null)
            return new Answer(text("local.unknown"), null);
        var customs = com.jgeted.sagadyssey.social.settlement.SettlementCustomsData.get(level.getServer())
                .forSettlement(npc.getHomeSettlementId());
        if (customs == null) return new Answer(text("local.unknown"), null);
        String key = customs.publicHiringRequired() ? "local.market_hiring" : "local.market";
        return new Answer(text(key, customs.marketDay() + 1), KnowledgeSourceKind.SELF_REPORT);
    }

    static boolean canInspectTool(ServerPlayer viewer, NpcBase npc) {
        var held = viewer.getMainHandItem();
        return npc.getProfession() == NpcProfession.BLACKSMITH && held.isDamageableItem() && held.getDamageValue() > 0;
    }

    static Answer inspectTool(ServerPlayer viewer, NpcBase npc) {
        if (!canInspectTool(viewer, npc)) return new Answer(text("tool.need_held"), null);
        var held = viewer.getMainHandItem();
        String key = held.getDamageValue() * 2L >= held.getMaxDamage() ? "tool.heavy_wear" : "tool.light_wear";
        return new Answer(text(key), KnowledgeSourceKind.OBSERVATION);
    }

    static Answer background(ServerPlayer viewer, UUID viewerId, NpcBase npc) {
        var server = viewer.level().getServer();
        UUID speakerId = npc.getCharacterId();
        var household = HouseholdData.get(server).forMember(speakerId);
        if (household != null && household.contains(viewerId)) {
            return new Answer(text("background.household", household.name()), KnowledgeSourceKind.SELF_REPORT);
        }
        NpcLifeRecord life = NpcLifeData.get(server).record(speakerId);
        if (life != null && life.originSettlementId() != null) {
            var origin = SettlementRegistryData.get(server).byId(life.originSettlementId());
            if (origin != null && !origin.name().isBlank()) {
                String name = origin.name();
                return new Answer(text("background.origin", name.substring(0, Math.min(64, name.length()))),
                        KnowledgeSourceKind.SELF_REPORT);
            }
        }
        return new Answer(text("background.unknown"), null);
    }

    static Answer news(ServerPlayer viewer, NpcBase npc, long now) {
        var knowledge = KnowledgeStateData.get(viewer.level().getServer());
        var latest = knowledge.beliefsKnownBy(npc.getCharacterId()).stream()
                .filter(LocalNewsService::shareable)
                .filter(belief -> belief.lastConfirmedAt() <= now)
                .max(Comparator.comparing((BeliefRecord belief) -> !belief.staleAt(now))
                        .thenComparingLong(BeliefRecord::lastConfirmedAt)
                        .thenComparing(BeliefRecord::id));
        if (latest.isEmpty()) return new Answer(text("news.unknown"), null);
        BeliefRecord belief = latest.get();
        boolean road = belief.key().predicate().equals("road.water");
        if (belief.staleAt(now)) return new Answer(text(road ? "news.road_stale" : "news.stale"), belief.source());
        return new Answer(LocalNewsService.speech(belief, knowledge.isCorrection(belief.id())), belief.source(), belief);
    }

    static Answer recentLife(ServerPlayer viewer, UUID viewerId, NpcBase npc, long now) {
        var server = viewer.level().getServer();
        var record = NpcLifeData.get(server).record(npc.getCharacterId());
        if (record == null) return new Answer(text("recent.unknown"), null);
        var household = HouseholdData.get(server).forMember(npc.getCharacterId());
        boolean householdMember = household != null && household.contains(viewerId);
        if (householdMember) {
            for (var memory : record.memories()) {
                if (!memory.active(now) || memory.happenedAt() > now || memory.subjectCharacterId() == null) continue;
                String key = switch (memory.type()) {
                    case com.jgeted.sagadyssey.social.household.HouseholdBereavement.FUNERAL_MEMORY -> "recent.household_funeral";
                    case com.jgeted.sagadyssey.social.household.HouseholdBereavement.LOSS_MEMORY -> "recent.household_bereavement";
                    default -> null;
                };
                if (key != null && com.jgeted.sagadyssey.social.household.HouseholdBereavement.report(
                        server, viewerId, memory.subjectCharacterId(), now) != null) {
                    var deceased = com.jgeted.sagadyssey.social.character.CharacterRegistryData.get(server)
                            .byId(memory.subjectCharacterId());
                    return new Answer(text(key, deceased.name()), KnowledgeSourceKind.SELF_REPORT);
                }
            }
            var returned = com.jgeted.sagadyssey.social.combat.NaturalConflictData.homecoming(server, npc.getCharacterId());
            if (returned.isPresent() && now >= returned.get().arrivedAt() && now - returned.get().arrivedAt() < 72_000) {
                return new Answer(text("recent.homecoming"), KnowledgeSourceKind.SELF_REPORT);
            }
        }
        for (var memory : record.memories()) {
            if (!memory.active(now)) continue;
            String key = switch (memory.type()) {
                case "neighbor_food_borrowed" -> "recent.borrowed";
                case "neighbor_food_gift" -> "recent.helped";
                case "neighbor_food_returned" -> "recent.returned";
                case "neighbor_food_provided" -> "recent.provided";
                case "neighbor_food_repaid" -> "recent.repaid";
                case "family_meal" -> householdMember ? "recent.meal" : null;
                default -> memory.type().startsWith("reading_lesson:") ? "recent.lesson"
                        : memory.type().startsWith("craft_training:") ? "recent.craft_training"
                        : memory.type().startsWith("resident_introduction:") && viewerId.equals(memory.subjectCharacterId())
                            ? "recent.introduction_arrived"
                        : memory.type().startsWith("neighbor_harvest:") ? "recent.neighbor_harvest" : null;
            };
            if (key != null) return new Answer(text(key), KnowledgeSourceKind.SELF_REPORT);
        }
        var migration = com.jgeted.sagadyssey.social.household.ResidentWorkMigrationData.existing(server);
        var application = migration == null ? null : migration.application(npc.getCharacterId());
        if (application != null) {
            var introduction = com.jgeted.sagadyssey.social.household.ResidentIntroduction.forViewer(application, viewerId);
            String state = application.getStringOr("State", "");
            if (introduction != null && application.contains("PaidTrial")) {
                var trial = application.getCompoundOrEmpty("PaidTrial");
                String trialLine = switch (state) {
                    case "WAITING" -> "recent.paid_trial_booked";
                    case "WALKING", "WAIT_DESTINATION" -> trial.contains("PaidAt")
                            ? "recent.paid_trial_paid" : "recent.paid_trial_pending";
                    default -> null;
                };
                if (trialLine != null) return new Answer(text(trialLine), KnowledgeSourceKind.SELF_REPORT);
            }
            if (introduction != null && "WAITING".equals(state)) {
                String key = introduction.releaseAt() < 0 ? "recent.introduction_release"
                        : introduction.admissionAt() < 0 ? "recent.introduction_host" : "recent.introduction_admitted";
                return new Answer(text(key), KnowledgeSourceKind.SELF_REPORT);
            }
            String key = switch (state) {
                case "WAITING", "WAIT_DESTINATION" -> "recent.move_application";
                case "WALKING" -> "recent.moving";
                default -> null;
            };
            if (key != null && (!application.contains("Introduction") || introduction != null))
                return new Answer(text(key), KnowledgeSourceKind.SELF_REPORT);
        }
        UUID origin = record.originSettlementId();
        UUID workplace = record.institutionWorkplaceSettlementId();
        if (origin != null && workplace != null && !origin.equals(workplace)) {
            var settlement = SettlementRegistryData.get(server).byId(workplace);
            if (settlement != null && !settlement.name().isBlank()) {
                return new Answer(text("recent.moved", settlement.name()), KnowledgeSourceKind.SELF_REPORT);
            }
        }
        return new Answer(text("recent.unknown"), null);
    }

    static Component source(KnowledgeSourceKind source) {
        return text("source." + source.name().toLowerCase(Locale.ROOT));
    }

    record Answer(Component line, @Nullable KnowledgeSourceKind source, @Nullable BeliefRecord report) {
        Answer(Component line, @Nullable KnowledgeSourceKind source) { this(line, source, null); }
    }
}
