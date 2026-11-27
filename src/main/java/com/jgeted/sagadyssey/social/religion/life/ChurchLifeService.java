package com.jgeted.sagadyssey.social.religion.life;

import net.minecraft.core.UUIDUtil;

import com.jgeted.sagadyssey.knowledge.*;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.npc.entity.NpcCommand;
import com.jgeted.sagadyssey.social.household.HouseholdBereavement;
import com.jgeted.sagadyssey.social.household.HouseholdData;
import com.jgeted.sagadyssey.social.institution.*;
import com.jgeted.sagadyssey.social.justice.*;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData.Language;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.production.*;
import com.jgeted.sagadyssey.social.religion.*;
import com.jgeted.sagadyssey.worldsim.rights.*;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import net.minecraft.server.network.Filterable;
import java.util.*;

/** Local observation, explicit invitations and real documents; never global faith/technology points. */
public final class ChurchLifeService {
    private ChurchLifeService(){}
    public static ChurchActivity schedule(MinecraftServer s,UUID id,TempleRecord t,ChurchActivity.Kind kind,
            BlockPos venue,UUID subject,UUID source,List<UUID> invited,int minimum,long start,long end,int duration){
        var d=ChurchLifeData.get(s);var a=new ChurchActivity(id,t.id(),kind,venue,subject,source,invited,Set.of(),minimum,start,end,duration,null,ChurchActivity.Stage.PLANNED,0,0,start,s.overworld().getGameTime(),"公开邀请尚未代替到场或同意");
        var old=d.activities().stream().filter(v->v.id().equals(id)).findFirst().orElse(null);if(old!=null){if(!old.sameIntent(a))throw new IllegalStateException("different invitation under same id");return old;}
        if(venue.distSqr(t.counter())>96*96)throw new IllegalArgumentException("outside explicitly known local chapel");
        if(source!=null){var doc=d.record(source);if(!doc.temple().equals(t.id())||!published(s,doc)||kind==ChurchActivity.Kind.LESSON&&doc.access()!=ChurchRecord.Access.PUBLIC_TEXT)throw new IllegalStateException("lesson/copy requires a published, lawfully available local source");}
        if((kind==ChurchActivity.Kind.RITE||kind==ChurchActivity.Kind.LESSON||kind==ChurchActivity.Kind.FUNERAL)&&minimum<1)throw new IllegalArgumentException("assembly requires actual participants");
        d.put(a);return a;
    }
    public static ChurchActivity consent(MinecraftServer s,UUID id,LivingEntity actor){var d=ChurchLifeData.get(s);var a=d.activity(id);var t=ReligionData.get(s).temple(a.temple());
        if(!ReligionService.near(actor,t))throw new IllegalStateException("请先到本地教堂，不能远程替别人同意");
        var next=a.accept(ReligionService.character(actor));d.put(next);return next;}

    public static void witnessedDeath(LivingEntity body, UUID deceased) {
        if (!(body.level() instanceof net.minecraft.server.level.ServerLevel level)) return;
        HouseholdBereavement.observeDeath(level, body, deceased);
    }

    public static ChurchActivity requestFuneral(MinecraftServer server, TempleRecord temple,
                                                 LivingEntity reporter, UUID deceased, NpcBase officiant) {
        UUID person = ReligionService.currentCharacter(reporter);
        long now = server.overworld().getGameTime();
        if (person == null || reporter.isSpectator() || reporter.isSleeping() || officiant.isSleeping() || officiant.getTarget() != null
                || !present(reporter, temple, temple.counter()) || !present(officiant, temple, temple.counter())
                || reporter.distanceToSqr(officiant) > 16 || !reporter.hasLineOfSight(officiant)
                || !officiant.hasLineOfSight(reporter) || !ReligionService.authorized(officiant, temple.id(), ChurchActivity.Kind.FUNERAL.power)
                || !SocialLanguageData.get(server).canConverse(person, officiant.getCharacterId())) {
            throw new IllegalStateException("请当面找有权主持且能听懂的教区人员");
        }
        var report = HouseholdBereavement.report(server, person, deceased, now);
        if (report == null) throw new IllegalStateException("须由目击者或已被目击者当面告知的同户者提出");
        UUID id = reportedFuneral(temple.id(), deceased);
        var church = ChurchLifeData.get(server);
        var existing = church.activities().stream().filter(activity -> activity.id().equals(id)).findFirst().orElse(null);
        if (existing != null) return existing;
        var invited = new ArrayList<UUID>();
        invited.add(person);
        var home = HouseholdData.get(server).forMember(deceased);
        if (home != null) for (var member : home.members()) {
            UUID relative = member.characterId();
            if (invited.size() == 16) break;
            if (!relative.equals(person) && !relative.equals(officiant.getCharacterId())
                    && HouseholdBereavement.belongsToHousehold(server, relative, deceased)
                    && HouseholdBereavement.report(server, relative, deceased, now) != null) invited.add(relative);
        }
        var scheduled = schedule(server, id, temple, ChurchActivity.Kind.FUNERAL, temple.counter(), deceased,
                null, invited, 1, now, now + 2_400, 60);
        if (!officiant.getCharacterId().equals(person)) {
            KnowledgeStateData.get(server).testimony(officiant.getCharacterId(), person, report.key(), report.displayValue(),
                    PrecisionBand.CATEGORY, .7, now, 2_400, DisclosurePolicy.PRIVATE);
        }
        var confirmed = scheduled.accept(person).claim(officiant.getCharacterId(), now);
        church.put(confirmed);
        return confirmed;
    }

    private static UUID reportedFuneral(UUID temple, UUID deceased) {
        return ContainerIds.named("reported-funeral:" + temple + ":" + deceased);
    }

    private static boolean isReportedFuneral(ChurchActivity activity) {
        return activity.kind() == ChurchActivity.Kind.FUNERAL
                && activity.id().equals(reportedFuneral(activity.temple(), activity.subject()));
    }

    public static AlmsCase requestBereavementAid(MinecraftServer server, TempleRecord temple, LivingEntity applicant,
                                                UUID deceased, int quantity) {
        UUID person = ReligionService.currentCharacter(applicant);
        long now = server.overworld().getGameTime();
        if (person == null || applicant.isSpectator() || applicant.isSleeping() || !present(applicant, temple, temple.counter())
                || !HouseholdBereavement.belongsToHousehold(server, person, deceased)
                || HouseholdBereavement.report(server, person, deceased, now) == null)
            throw new IllegalStateException("请已知死讯的同户者本人到接待处说明眼下的口粮需要");
        if (quantity < 1 || quantity > temple.portion()) throw new IllegalArgumentException("份额须符合本地教区的救济上限");
        return ReligionService.request(server, temple, applicant, new ItemFingerprint("minecraft:bread", 0),
                quantity, "家中有丧事，本人请求一份临时口粮");
    }

    static BeliefRecord funeralReport(MinecraftServer server, ChurchActivity activity, long now) {
        return KnowledgeStateData.get(server).beliefsAbout(activity.host(), activity.subject()).stream()
                .filter(report -> report.key().predicate().equals("church.death_report")
                        && report.lastConfirmedAt() <= now && !report.staleAt(now)).findFirst().orElse(null);
    }

    private static void inviteLocalMourners(MinecraftServer server, ChurchActivity activity, long now) {
        if (activity.host() == null || activity.stage() == ChurchActivity.Stage.SETTLING || now > activity.deadline()
                || !(ReligionService.body(server, activity.host()) instanceof NpcBase host)
                || host.isSleeping() || host.getTarget() != null
                || !ReligionService.authorized(host, activity.temple(), ChurchActivity.Kind.FUNERAL.power)) return;
        var temple = ReligionData.get(server).temple(activity.temple());
        if (!present(host, temple, activity.venue())) return;
        var languages = SocialLanguageData.get(server);
        var accepted = activity;
        for (UUID person : activity.invited()) {
            if (accepted.consent().contains(person) || !(ReligionService.body(server, person) instanceof NpcBase npc)
                    || npc.getCommand() != NpcCommand.WORK || npc.isSleeping() || npc.getTarget() != null
                    || !present(npc, temple, activity.venue()) || host.distanceToSqr(npc) > 16
                    || !host.hasLineOfSight(npc) || !npc.hasLineOfSight(host)
                    || !languages.canConverse(activity.host(), person)
                    || !HouseholdBereavement.belongsToHousehold(server, person, activity.subject())
                    || HouseholdBereavement.report(server, person, activity.subject(), now) == null) continue;
            accepted = accepted.accept(person);
        }
        if (accepted != activity) ChurchLifeData.get(server).put(accepted);
    }
    public static ChurchActivity postpone(MinecraftServer server, UUID id, LivingEntity actor, long delay) {
        var data = ChurchLifeData.get(server);
        var activity = data.activity(id);
        var temple = ReligionData.get(server).temple(activity.temple());
        UUID person = ReligionService.currentCharacter(actor);
        long now = server.overworld().getGameTime();
        if (delay < 200 || delay > 168_000 || !ReligionService.near(actor, temple)
                || person == null || !InstitutionData.get(server).authority(SubjectRef.character(person), temple.id(),
                        activity.kind().power, now).allowed()
                || ProductionBatchData.get(server).batch(id) != null) {
            throw new IllegalStateException("只能在本地改期尚未开始且有权安排的事务");
        }
        return data.reschedule(id, Math.max(now, activity.scheduled()) + delay, now);
    }
    public static boolean present(LivingEntity e,TempleRecord t,BlockPos pos){return e!=null&&e.isAlive()&&e.level().dimension().identifier().toString().equals(t.alms().dimension())&&ReligionService.interacting(e,pos);}
    public static boolean usable(MinecraftServer s,TempleRecord t,BlockPos p){var l=SupplyFlowService.level(s,t.alms().dimension());return l!=null&&l.hasChunkAt(p)&&l.getBlockState(p).getCollisionShape(l,p).isEmpty()&&l.getBlockState(p.above()).getCollisionShape(l,p.above()).isEmpty()&&l.getBlockState(p.below()).isCollisionShapeFullBlock(l,p.below());}
    public static List<UUID> attendees(MinecraftServer server, ChurchActivity activity, NpcBase host) {
        var temple = ReligionData.get(server).temple(activity.temple());
        return activity.invited().stream().filter(activity.consent()::contains).filter(id -> {
            var listener = ReligionService.body(server, id);
            return present(listener, temple, activity.venue()) && host.hasLineOfSight(listener)
                    && host.distanceToSqr(listener) <= 36;
        }).toList();
    }

    static List<UUID> lessonListeners(MinecraftServer server, ChurchActivity activity, NpcBase host, List<UUID> present) {
        var source = ChurchLifeData.get(server).record(activity.source());
        return present.stream().filter(id -> {
            var listener = ReligionService.body(server, id);
            return listener != null && !listener.isSleeping() && listener.hasLineOfSight(host)
                    && canAccess(server, source, id)
                    && SocialLanguageData.get(server).canHear(host.getCharacterId(), id, source.language());
        }).toList();
    }
    public static boolean published(MinecraftServer s,ChurchRecord r){if(r.activity()==null)return true;var a=ChurchLifeData.get(s).activity(r.activity());return a.stage()==ChurchActivity.Stage.SETTLING||a.stage()==ChurchActivity.Stage.COMPLETED;}
    private static boolean canAccess(MinecraftServer s,ChurchRecord r,UUID person){if(person==null||!published(s,r)||!DictationFees.canReadCopy(s,r,person))return false;
        return switch(r.access()){case PUBLIC_TEXT->true;case PUBLIC_INDEX,OFFICE_RESTRICTED->InstitutionData.get(s).authority(SubjectRef.character(person),r.temple(),OfficeAuthority.MANAGE_LIBRARY,s.overworld().getGameTime()).allowed();case PARTY_ONLY,CONFIDENTIAL->r.parties().contains(person)||r.author().equals(person);};}
    public static boolean canRead(MinecraftServer server, ChurchRecord record, UUID person) {
        return canAccess(server, record, person) && SocialLanguageData.get(server).forPerson(person, record.language()).reads();
    }

    public static boolean canReadBook(MinecraftServer server, UUID person, ItemStack book) {
        if (book.isEmpty()) return false;
        return checkBook(server, person, book, false);
    }

    static boolean learnBook(MinecraftServer server, UUID person, ItemStack book) {
        return checkBook(server, person, book, true);
    }

    private static boolean checkBook(MinecraftServer server, UUID person, ItemStack book, boolean learn) {
        var records = recordsForBook(server, book);
        if (records.isEmpty()) return !ChurchBooks.managed(book)
                && SocialLanguageData.get(server).forPerson(person, Language.VERNACULAR).reads();
        if (records.stream().anyMatch(record -> !canRead(server, record, person))) return false;
        if (learn) records.forEach(record -> learnDocument(server, person, record, null));
        return true;
    }

    static List<ChurchRecord> recordsForBook(MinecraftServer server, ItemStack book) {
        var fingerprint = ItemFingerprint.of(book);
        return ChurchLifeData.get(server).records().stream()
                .filter(record -> fingerprint.equals(record.physical())).toList();
    }
    public static boolean physicalPresent(MinecraftServer s,ChurchRecord r){if(r.physical()==null)return true;var t=ReligionData.get(s).temple(r.temple());var box=SupplyFlowService.container(s,t.treasury());if(box==null)return false;var resolver=new RightsService(RightsStateData.get(s));for(int slot=0;slot<box.getContainerSize();slot++)if(r.physical().matches(box.getItem(slot))&&resolver.can(SubjectRef.institution(t.id()),AssetRight.USE,t.treasury().containerId(),slot,r.physical(),s.overworld().getGameTime()).status()==RightsVerdict.Status.ALLOW)return true;return false;}
    public static String read(MinecraftServer s,UUID id,LivingEntity reader){var d=ChurchLifeData.get(s);var r=d.record(id);var t=ReligionData.get(s).temple(r.temple());UUID person=ReligionService.currentCharacter(reader);if(person==null)throw new IllegalStateException("当前没有可用的在生人物；查询不会创建人物");
        if(!present(reader,t,r.physical()==null?t.counter():t.treasury().position())||!canRead(s,r,person)||!physicalPresent(s,r))throw new IllegalStateException("文书不在场、不可查阅或无本人的合法查阅资格");
        learn(s,person,r);return r.title()+"："+r.text()+"（作者="+r.author()+"；成文="+r.authoredAt()+"；来源="+(r.source()==null?"现场记录/原书":r.source())+"；可信度="+r.confidence()+"）";}
    public static List<String> index(MinecraftServer s,TempleRecord t,LivingEntity reader){if(!ReligionService.near(reader,t))throw new IllegalStateException("请到本地接待处");UUID person=ReligionService.currentCharacter(reader);if(person==null)throw new IllegalStateException("当前没有可用的在生人物；查询不会创建人物");
        return ChurchLifeData.get(s).records().stream().filter(r->r.temple().equals(t.id())&&published(s,r)).filter(r->r.access()==ChurchRecord.Access.PUBLIC_TEXT||r.access()==ChurchRecord.Access.PUBLIC_INDEX||canRead(s,r,person)).map(r->r.id()+" "+r.title()+"（"+r.authoredAt()+"，仅目录不是全文）").toList();}
    public static void learn(MinecraftServer server, UUID person, ChurchRecord record) {
        if (canRead(server, record, person)) learnDocument(server, person, record, null);
    }

    private static void learnDocument(MinecraftServer server, UUID person, ChurchRecord record, UUID reader) {
        learnDocument(server, person, record, reader, record.text());
    }

    private static void learnDocument(MinecraftServer server, UUID person, ChurchRecord record, UUID reader, String heardText) {
        var knowledge = KnowledgeStateData.get(server);
        var key = new FactKey(record.temple(), record.predicate(), record.id().toString());
        long now = server.overworld().getGameTime();
        var disclosure = record.access() == ChurchRecord.Access.PUBLIC_TEXT ? DisclosurePolicy.PUBLIC : DisclosurePolicy.PRIVATE;
        if (reader == null) {
            knowledge.document(person, record.id(), key, record.text(), PrecisionBand.CATEGORY,
                    record.confidence(), now, 0, disclosure);
        } else {
            knowledge.heardDocument(person, reader, record.id(), key, heardText, record.confidence(), now, disclosure);
        }
    }

    public static String readAloud(MinecraftServer server, UUID id, LivingEntity reader,
                                   LivingEntity listener, Language spoken) {
        var record = ChurchLifeData.get(server).record(id);
        var rendition = validateReading(server, record, reader, listener, spoken);
        learnDocument(server, ReligionService.currentCharacter(listener), record, ReligionService.currentCharacter(reader), rendition.body());
        return rendition.title() + "：" + rendition.body();
    }

    private static ChurchTranslations.Text validateReading(MinecraftServer server, ChurchRecord record, LivingEntity reader,
                                        LivingEntity listener, Language spoken) {
        var temple = ReligionData.get(server).temple(record.temple());
        UUID speaker = ReligionService.currentCharacter(reader);
        UUID recipient = ReligionService.currentCharacter(listener);
        BlockPos place = record.physical() == null ? temple.counter() : temple.treasury().position();
        if (speaker == null || recipient == null || speaker.equals(recipient) || reader.level() != listener.level()
                || reader.isSpectator() || listener.isSpectator()
                || !canRead(server, record, speaker) || !canAccess(server, record, recipient)
                || !present(reader, temple, place) || !present(listener, temple, place)
                || reader.isSleeping() || listener.isSleeping() || reader.distanceToSqr(listener) > 4 || !reader.hasLineOfSight(listener)
                || !listener.hasLineOfSight(reader) || !physicalPresent(server, record)
                || !SocialLanguageData.get(server).canHear(speaker, recipient, spoken)) {
            throw new IllegalStateException("无法在此合法代读这份文书");
        }
        return ChurchTranslations.resolve(server, record, spoken);
    }

    public static String requestReading(MinecraftServer server, UUID id, NpcBase clerk,
                                        LivingEntity requester, Language spoken) {
        var record = ChurchLifeData.get(server).record(id);
        validateClerkReading(server, record, clerk, requester, spoken);
        return readAloud(server, id, clerk, requester, spoken);
    }

    static void validateClerkReading(MinecraftServer server, ChurchRecord record, NpcBase clerk,
                                     LivingEntity requester, Language spoken) {
        UUID listener = ReligionService.currentCharacter(requester);
        if (listener == null || clerk.getTarget() != null || !ReligionService.authorized(clerk, record.temple(),
                OfficeAuthority.MANAGE_LIBRARY)
                || !SocialLanguageData.get(server).canHear(listener, clerk.getCharacterId(), spoken)) {
            throw new IllegalStateException("请找在场且听得懂请求的教区书记");
        }
        validateReading(server, record, clerk, requester, spoken);
    }

    public static int announce(MinecraftServer server, UUID id, LivingEntity reader, Language spoken) {
        var record = ChurchLifeData.get(server).record(id);
        var temple = ReligionData.get(server).temple(record.temple());
        UUID speaker = ReligionService.currentCharacter(reader);
        var place = record.physical() == null ? temple.counter() : temple.treasury().position();
        if (speaker == null || record.access() != ChurchRecord.Access.PUBLIC_TEXT
                || !canRead(server, record, speaker) || !present(reader, temple, place) || !physicalPresent(server, record)) {
            throw new IllegalStateException("只有在场可查阅的公开文书可以公告");
        }
        if (!(reader.level() instanceof net.minecraft.server.level.ServerLevel level)) return 0;
        var languages = SocialLanguageData.get(server);
        var rendition = ChurchTranslations.resolve(server, record, spoken);
        int heard = 0;
        var listeners = level.getEntitiesOfClass(LivingEntity.class, reader.getBoundingBox().inflate(8),
                entity -> entity != reader && entity.isAlive() && !entity.isSleeping()
                        && reader.distanceToSqr(entity) <= 64 && reader.hasLineOfSight(entity));
        listeners.sort(Comparator.<LivingEntity>comparingDouble(reader::distanceToSqr).thenComparingInt(LivingEntity::getId));
        for (LivingEntity listener : listeners) {
            if (heard >= 32) break;
            UUID person = ReligionService.currentCharacter(listener);
            if (person == null || !languages.canHear(speaker, person, spoken)) continue;
            learnDocument(server, person, record, speaker, rendition.body());
            if (listener instanceof net.minecraft.server.level.ServerPlayer player) {
                player.sendSystemMessage(Component.literal(rendition.title() + "：" + rendition.body()));
            }
            heard++;
        }
        return heard;
    }

    public static boolean checkPublicArchive(MinecraftServer server, UUID id, LivingEntity archivist) {
        var record = ChurchLifeData.get(server).record(id);
        var temple = ReligionData.get(server).temple(record.temple());
        UUID checker = ReligionService.currentCharacter(archivist);
        if (checker == null || record.physical() == null || record.access() != ChurchRecord.Access.PUBLIC_TEXT
                || !canRead(server, record, checker) || !present(archivist, temple, temple.treasury().position())
                || !InstitutionData.get(server).authority(SubjectRef.character(checker), temple.id(),
                        OfficeAuthority.MANAGE_LIBRARY, server.overworld().getGameTime()).allowed()) {
            throw new IllegalStateException("需要在场并有权核对公开库藏的书记");
        }
        var knowledge = KnowledgeStateData.get(server);
        long now = server.overworld().getGameTime();
        boolean found = physicalPresent(server, record);
        String state = found ? "PRESENT" : "NOT_FOUND";
        var key = new FactKey(temple.id(), "church.archive_availability", record.id().toString());
        var previous = knowledge.beliefsAbout(checker, temple.id()).stream()
                .filter(belief -> belief.key().equals(key) && belief.source() == KnowledgeSourceKind.OBSERVATION)
                .findFirst().orElse(null);
        if (previous != null && !previous.displayValue().equals(state)) {
            knowledge.correct(checker, previous.id(), previous.revision(), state, PrecisionBand.CATEGORY, 0.95, now, 24_000);
        } else {
            knowledge.observe(checker, key, state, PrecisionBand.CATEGORY, 0.95,
                    "亲自核对库藏", now, 24_000, DisclosurePolicy.PUBLIC);
        }
        return found;
    }

    public static ChurchRecord dictate(MinecraftServer server, TempleRecord temple, LivingEntity author,
                                      NpcBase scribe, Language written, String title, String statement) {
        UUID requester = ReligionService.currentCharacter(author);
        UUID writer = ReligionService.currentCharacter(scribe);
        var languages = SocialLanguageData.get(server);
        if (requester == null || writer == null || requester.equals(writer)
                || !present(author, temple, temple.counter()) || !present(scribe, temple, temple.counter())
                || !atDictationCounter(server, temple, author, scribe)
                || !languages.forPerson(writer, written).writes() || !languages.forPerson(writer, written).reads()
                || !ReligionService.authorized(scribe, temple.id(), ChurchActivity.Kind.COPY.power)) {
            throw new IllegalStateException("没有可以当面听取并代写的书记");
        }
        long now = server.overworld().getGameTime();
        var draft = new ChurchRecord(UUID.randomUUID(), temple.id(), null, null, requester,
                temple.treasury().containerId(), now, title, statement, ChurchRecord.Access.PARTY_ONLY,
                Set.of(requester, writer), 1, null, "church.dictation_draft", written);
        ChurchLifeData.get(server).putDictation(draft, author instanceof net.minecraft.server.level.ServerPlayer);
        return draft;
    }

    public static ChurchActivity confirmDictation(MinecraftServer server, UUID id, LivingEntity author) {
        var data = ChurchLifeData.get(server);
        var draft = data.record(id);
        UUID requester = ReligionService.currentCharacter(author);
        var temple = ReligionData.get(server).temple(draft.temple());
        if (requester == null || !requester.equals(draft.author()) || !draft.predicate().equals("church.dictation_draft")
                || !present(author, temple, temple.counter())) {
            throw new IllegalStateException("只能当面确认自己的口述草案");
        }
        UUID writer = draft.parties().stream().filter(person -> !person.equals(requester)).findFirst().orElseThrow();
        UUID activityId = DictationFees.activity(id);
        var existing = data.activities().stream().filter(activity -> activity.id().equals(activityId)).findFirst();
        if (existing.isPresent()) return existing.get();
        if (!(ReligionService.body(server, writer) instanceof NpcBase clerk)
                || !atDictationCounter(server, temple, author, clerk)
                || !ReligionService.authorized(clerk, temple.id(), ChurchActivity.Kind.COPY.power)
                || !canRead(server, draft, writer)
                || !SocialLanguageData.get(server).forPerson(writer, draft.language()).writes()) {
            throw new IllegalStateException("书记当前无法接受草案");
        }
        long now = server.overworld().getGameTime();
        var activity = schedule(server, activityId, temple, ChurchActivity.Kind.COPY,
                temple.counter(), null, draft.id(), List.of(), 0, now, now + 1_200, 80).claim(writer, now);
        data.put(activity);
        return activity;
    }

    private static boolean atDictationCounter(MinecraftServer server, TempleRecord temple,
                                               LivingEntity author, NpcBase clerk) {
        UUID requester = ReligionService.currentCharacter(author);
        UUID scribe = ReligionService.currentCharacter(clerk);
        var languages = SocialLanguageData.get(server);
        return requester != null && scribe != null && present(author, temple, temple.counter())
                && present(clerk, temple, temple.counter()) && !author.isSleeping() && !clerk.isSleeping()
                && clerk.getTarget() == null && author.distanceToSqr(clerk) <= 9
                && author.hasLineOfSight(clerk) && clerk.hasLineOfSight(author)
                && languages.canHear(requester, scribe, Language.VERNACULAR)
                && languages.canHear(scribe, requester, Language.VERNACULAR);
    }
    /** An OP imports an existing written book, never invents its contents or authenticates its claims. */
    public static ChurchRecord catalogue(MinecraftServer s,TempleRecord t,int slot,ChurchRecord.Access access) {
        return catalogue(s, t, slot, access, Language.VERNACULAR);
    }
    public static ChurchRecord catalogue(MinecraftServer server, TempleRecord temple, int slot,
                                         ChurchRecord.Access access, Language language) {
        var box = SupplyFlowService.container(server, temple.treasury());
        if (box == null || !SupplyFlowService.validOwner(server, temple.treasury()) || slot < 0 || slot >= box.getContainerSize())
            throw new IllegalStateException("请核对原教区的库藏格");
        var stack = box.getItem(slot);
        var original = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
        if (!stack.is(Items.WRITTEN_BOOK) || original == null)
            throw new IllegalArgumentException("须将真实成书放入教区财库再登记");
        var fingerprint = ItemFingerprint.of(stack);
        var known = recordsForBook(server, stack);
        for (var record : known) {
            if (record.temple().equals(temple.id())) {
                ChurchBooks.sealImported(stack, record.id(), fingerprint);
                box.setChanged();
                return record;
            }
        }
        if (!known.isEmpty() || ChurchBooks.managed(stack))
            throw new IllegalStateException("这本书已有原登记，请到所属教区核对");
        String text = original.pages().stream().map(page -> page.raw().getString()).collect(java.util.stream.Collectors.joining("\n"));
        var id = ContainerIds.named("chapel-original-book:" + temple.id() + ":" + fingerprint);
        var record = new ChurchRecord(id, temple.id(), null, null, ContainerIds.named("book-author:" + original.author()),
                temple.treasury().containerId(), server.overworld().getGameTime(), original.title().raw(), text, access,
                Set.of(), .7, fingerprint, "church.source_text", language);
        ChurchLifeData.get(server).put(record);
        ChurchBooks.sealImported(stack, id, fingerprint);
        box.setChanged();
        return record;
    }

    public static ItemStack book(ChurchRecord record) {
        return ChurchBooks.create(record);
    }
    public static ChurchRecord prepareRecord(MinecraftServer s,ChurchActivity a,List<UUID> actual){var d=ChurchLifeData.get(s);var existing=d.findRecord(a.id());if(existing!=null)return existing;
        var t=ReligionData.get(s).temple(a.temple());String title=switch(a.kind()){case RITE->"集会记录";case LESSON->"教学记录";case COPY->"抄本";case VISIT->"探访记录";case MARRIAGE->"婚礼仪式记录";case FUNERAL->"丧礼仪式记录";case MAINTENANCE->"场所维护记录";case WATCH->"看守巡查记录";};
        String text=switch(a.kind()){case RITE->"主持者与受邀者实际到场，集会已举行。";case LESSON->"教员与学生当面查阅教材；知识来自该教材，不保证教材内容为真。";case COPY->d.record(a.source()).text();case VISIT->"本人同意的当面探访已完成；此记录不表示疾病已治愈。";case MARRIAGE->"双方明确同意并实际到场，婚礼仪式举行；家庭配偶登记须另行依法确认。";case FUNERAL->"收到死亡报告后举行丧礼；未凭此核实死亡、墓葬或遗产。";case MAINTENANCE->"已检查并维护本地指定步道支撑；未声称整个建筑已修复。";case WATCH->"看守在指定地点实际巡视；没有由后台全知生成犯罪判断。";};
        var access=a.kind()==ChurchActivity.Kind.MARRIAGE||a.kind()==ChurchActivity.Kind.VISIT||isReportedFuneral(a)?ChurchRecord.Access.PARTY_ONLY:a.kind()==ChurchActivity.Kind.COPY?d.record(a.source()).access():ChurchRecord.Access.PUBLIC_TEXT;
        UUID origin=a.source();
        if(a.kind()==ChurchActivity.Kind.FUNERAL){var report=funeralReport(s,a,s.overworld().getGameTime());if(report==null)throw new IllegalStateException("no current known death report");
            origin=isReportedFuneral(a)?ContainerIds.named("church-funeral-report:"+a.id()+":"+report.id()):report.id();if(d.findRecord(origin)==null){UUID author=report.provenanceChain().isEmpty()?a.host():report.provenanceChain().getFirst();d.put(new ChurchRecord(origin,a.temple(),null,null,author,t.treasury().containerId(),report.learnedAt(),"死亡报告（未核实）",report.displayValue(),ChurchRecord.Access.CONFIDENTIAL,Set.of(a.host()),report.confidence(),null,"church.death_report"));}}
        var parties=new HashSet<>(actual);parties.add(a.host());
        if (isReportedFuneral(a)) parties.addAll(a.invited());
        if (a.kind() == ChurchActivity.Kind.COPY) parties.addAll(d.record(a.source()).parties());
        var draft=new ChurchRecord(a.id(),a.temple(),a.id(),origin,a.host(),t.treasury().containerId(),s.overworld().getGameTime(),title,text,access,parties,a.kind()==ChurchActivity.Kind.COPY?d.record(a.source()).confidence():.9,null,"church."+a.kind().name().toLowerCase(Locale.ROOT),a.kind()==ChurchActivity.Kind.COPY?d.record(a.source()).language():Language.VERNACULAR);
        var r=a.kind().manuscript()?new ChurchRecord(draft.id(),draft.temple(),draft.activity(),draft.source(),draft.author(),draft.custodian(),draft.authoredAt(),draft.title(),draft.text(),draft.access(),draft.parties(),draft.confidence(),ItemFingerprint.of(book(draft)),draft.predicate(),draft.language()):draft;
        d.put(r);return r;}
    public static void publish(MinecraftServer s,ChurchActivity a,List<UUID> actual){var d=ChurchLifeData.get(s);var r=d.record(a.id());for(UUID person:actual)if(canRead(s,r,person))learn(s,person,r);learn(s,a.host(),r);
        if (isReportedFuneral(a)) {
            for (UUID person : actual) {
                if (d.exposure(a.id(), person) >= a.duration())
                    HouseholdBereavement.rememberFuneral(s, person, a.subject(), s.overworld().getGameTime());
            }
        }
        if (a.kind() == ChurchActivity.Kind.LESSON) {
            var source = d.record(a.source());
            learn(s, a.host(), source);
            for (var person : actual) {
                if (d.exposure(a.id(), person) >= a.duration() && canRead(s, source, a.host())
                        && canAccess(s, source, person)
                        && SocialLanguageData.get(s).canHear(a.host(), person, source.language())) {
                    learnDocument(s, person, source, a.host());
                    SocialLanguageData.get(s).completeReadingLesson(a.id(), person, source.language());
                    var life = com.jgeted.sagadyssey.social.life.NpcLifeData.get(s);
                    long now = s.overworld().getGameTime();
                    String memoryType = "reading_lesson:" + a.id();
                    var student = life.record(person);
                    if (student != null && student.memories().stream().noneMatch(memory -> memory.type().equals(memoryType))) {
                        life.remember(person, new com.jgeted.sagadyssey.social.life.NpcMemoryRecord(memoryType,
                                a.host(), "在书记指导下完成了一次阅读练习", 4, 20, now, now + 72_000), now);
                    }
                }
            }
        }
    }
    private static boolean committed(MinecraftServer s,ChurchActivity a){if(!a.kind().manuscript()||a.stage()==ChurchActivity.Stage.SETTLING||a.stage().closed())return false;var batch=ProductionBatchData.get(s).batch(a.id());if(batch==null||batch.status()!=ProductionBatchStatus.COMPLETED)return false;
        var d=ChurchLifeData.get(s);var r=d.record(a.id());var t=ReligionData.get(s).temple(a.temple());if(a.work()!=a.duration()||!batch.workerId().equals(a.host())||!batch.outputOwner().equals(SubjectRef.institution(a.temple()))||!batch.containerId().equals(t.treasury().containerId())||!batch.output().fingerprint().equals(r.physical())||!r.author().equals(a.host()))throw new IllegalStateException("committed manuscript receipt does not match fixed activity");
        var next=a.state(ChurchActivity.Stage.SETTLING,s.overworld().getGameTime(),"原生产提交已证明；只补文书结算，不重复扣物或制书");d.put(next);publish(s,next,List.copyOf(r.parties()));return true;}
    public static void cancel(MinecraftServer s,ChurchActivity a,String why){if(a.stage().closed()||committed(s,a))return;long now=s.overworld().getGameTime();if(a.stage()==ChurchActivity.Stage.SETTLING){ChurchLifeData.get(s).put(a.state(ChurchActivity.Stage.COMPLETED,now,"已结算活动只补收尾，不逆转真实结果"));return;}ProductionService.cancel(s,a.id(),now,why);RightsStateData.get(s).releaseReservations(a.token());ChurchLifeData.get(s).put(a.state(ChurchActivity.Stage.CANCELLED,now,why));}
    public static boolean venueFree(MinecraftServer s,ChurchActivity a){var d=ChurchLifeData.get(s);String dimension=ReligionData.get(s).temple(a.temple()).alms().dimension();return d.activities().stream().noneMatch(b->!b.id().equals(a.id())&&!b.stage().closed()&&b.stage()!=ChurchActivity.Stage.PLANNED&&ReligionData.get(s).temple(b.temple()).alms().dimension().equals(dimension)&&b.venue().distSqr(a.venue())<36);}
    public static ChurchCompact propose(MinecraftServer s,UUID id,TempleRecord t,SubjectRef partner,LivingEntity proposer,long expires,String terms){long now=s.overworld().getGameTime();UUID person=ReligionService.character(proposer);
        if(!ReligionService.near(proposer,t)||!represents(s,person,SubjectRef.institution(t.id()))&&!represents(s,person,partner))throw new IllegalStateException("须由在场且具有当前代表权的人物提出");
        if(partner.type()==SubjectRef.SubjectType.INSTITUTION){var i=InstitutionData.get(s).institution(partner.id());if(i==null||!i.active()||!Objects.equals(i.settlementId(),InstitutionData.get(s).institution(t.id()).settlementId()))throw new IllegalArgumentException("partner must be a real local council/guild/institution");}
        else if(partner.type()==SubjectRef.SubjectType.HOUSEHOLD){var h=com.jgeted.sagadyssey.social.household.HouseholdData.get(s).byId(partner.id());if(h==null||!Objects.equals(h.settlementId(),InstitutionData.get(s).institution(t.id()).settlementId()))throw new IllegalArgumentException("partner must be a real local household");}
        var d=ChurchLifeData.get(s);var old=d.compacts().stream().filter(c->c.id().equals(id)).findFirst().orElse(null);if(old!=null){if(!old.temple().equals(t.id())||!old.partner().equals(partner)||!old.terms().equals(terms)||old.expires()!=expires||!old.proposer().equals(person))throw new IllegalStateException("different compact under same id");return old;}
        var c=new ChurchCompact(id,t.id(),partner,terms,now,expires,person,null,null);d.put(c);return c;}
    private static boolean represents(MinecraftServer s,UUID actor,SubjectRef body){if(body.type()==SubjectRef.SubjectType.INSTITUTION)return InstitutionData.get(s).authority(SubjectRef.character(actor),body.id(),OfficeAuthority.NEGOTIATE_TREATY,s.overworld().getGameTime()).allowed();
        if(body.type()==SubjectRef.SubjectType.HOUSEHOLD){var h=com.jgeted.sagadyssey.social.household.HouseholdData.get(s).byId(body.id());return h!=null&&h.headCharacterId().equals(actor);}return false;}
    public static ChurchCompact sign(MinecraftServer s,UUID id,LivingEntity signer,boolean church){var d=ChurchLifeData.get(s);var c=d.compact(id);var t=ReligionData.get(s).temple(c.temple());UUID person=ReligionService.character(signer);long now=s.overworld().getGameTime();
        if(!ReligionService.near(signer,t)||now>=c.expires()||!represents(s,person,church?SubjectRef.institution(c.temple()):c.partner()))throw new IllegalStateException("签署须在场、未过期且持有效代表权；不是同阵营就可代签");
        var next=c.sign(church,person);d.put(next);
        KnowledgeStateData.get(s).selfReport(person,person,new FactKey(c.temple(),"church.compact_signature",id.toString()),"本人以当前代表权同意的地方协定："+c.terms(),PrecisionBand.CATEGORY,1,now,0,DisclosurePolicy.PRIVATE);
        if(next.active(now)&&d.findRecord(id)==null){var parties=new HashSet<UUID>();parties.add(c.proposer());parties.add(next.templeSigner());parties.add(next.partnerSigner());var r=new ChurchRecord(id,c.temple(),null,null,c.proposer(),t.treasury().containerId(),now,"地方合作协定",c.terms()+"；仅承诺所述本地义务，不自动转移财产、强制参会或保证履约。",ChurchRecord.Access.PARTY_ONLY,parties,.9,null,"church.compact");d.put(r);
            if(c.partner().type()==SubjectRef.SubjectType.INSTITUTION)InstitutionData.get(s).setRelation(new InstitutionRelation(c.temple(),c.partner().id(),InstitutionRelationKind.TRADE_COMPACT,now,c.expires(),"specific chapel compact "+id));
        }return next;}
    public static void tick(MinecraftServer s){long now=s.overworld().getGameTime();var d=ChurchLifeData.get(s);
        if (now % 20 == 0) for (var a : d.activities()) {
            if (isReportedFuneral(a) && !a.stage().closed()) inviteLocalMourners(s, a, now);
        }
        for(var a:d.activities())if(!a.stage().closed()){if(a.stage()==ChurchActivity.Stage.SETTLING&&now-a.updated()>=30)d.put(a.state(ChurchActivity.Stage.COMPLETED,now,"作业已提交，有限散会结束，场所释放"));else if(committed(s,a))continue;else if(a.stage()!=ChurchActivity.Stage.SETTLING&&now>a.deadline())cancel(s,a,"超过公开时间窗口，延期预算已结束；释放场所和材料");}
        for(var c:d.calendars())if(c.count()<c.limit()&&now>=c.next()){
            var t=ReligionData.get(s).temple(c.temple());long time=c.next();UUID id=ContainerIds.named("chapel-calendar:"+c.id()+":"+c.count());
            schedule(s,id,t,ChurchActivity.Kind.RITE,c.venue(),null,null,c.invited(),c.minimum(),time,time+Math.min(1200,c.interval()-1),60);
            d.put(new ChurchLifeData.Calendar(c.id(),c.temple(),c.venue(),c.invited(),c.minimum(),c.interval(),c.first(),c.count()+1,c.limit()));
        }
    }
    /** Evidence enters an open local case. It does not convict, change faction standings, or expose secrets. */
    public static DisputeRecord complain(MinecraftServer s,LivingEntity actor,UUID record,UUID forum,String allegation){
        var r=ChurchLifeData.get(s).record(record);read(s,record,actor);UUID person=ReligionService.character(actor);var inst=InstitutionData.get(s);var temple=inst.institution(r.temple());var court=inst.institution(forum);
        if(court==null||!court.active()||!Objects.equals(temple.settlementId(),court.settlementId()))throw new IllegalArgumentException("须向本地实际受理机构提交");
        if(allegation==null||allegation.isBlank()||allegation.length()>256)throw new IllegalArgumentException("specific allegation required");
        UUID id=ContainerIds.named("chapel-complaint:"+person+":"+record+":"+forum+":"+allegation);var justice=JusticeData.get(s);var old=justice.dispute(id);if(old!=null)return old;
        var compact=ChurchLifeData.get(s).compacts().stream().filter(c->c.id().equals(record)).findFirst().orElse(null);
        var claimant=compact!=null&&represents(s,person,compact.partner())?compact.partner():SubjectRef.character(person);
        AdjudicationService.file(justice,inst,id,forum,temple.settlementId(),claimant,SubjectRef.institution(r.temple()),DisputeType.JURISDICTION,allegation,s.overworld().getGameTime());
        if(compact!=null&&compact.partner().type()==SubjectRef.SubjectType.INSTITUTION&&compact.active(s.overworld().getGameTime()))inst.setRelation(new InstitutionRelation(compact.temple(),compact.partner().id(),InstitutionRelationKind.JURISDICTION_DISPUTE,s.overworld().getGameTime(),compact.expires(),"specific compact dispute "+id));
        return AdjudicationService.submitEvidence(justice,id,new EvidenceRef(ContainerIds.named("church-evidence:"+id),EvidenceKind.CHURCH_RECORD,r.id(),SubjectRef.character(person),s.overworld().getGameTime(),"文书来源、作者、时间与可信度可复核；申诉本身不构成有罪结论"));}
}
