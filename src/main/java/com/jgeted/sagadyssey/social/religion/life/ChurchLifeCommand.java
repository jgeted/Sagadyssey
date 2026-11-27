package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.core.MinecraftApi;

import com.jgeted.sagadyssey.knowledge.*;
import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.institution.*;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.language.SocialLanguageData.Language;
import com.jgeted.sagadyssey.social.religion.*;
import com.mojang.brigadier.arguments.*;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.*;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.util.*;

/** Ordinary menus disclose local public invitations and lawful records, never hidden truth. */
@EventBusSubscriber(modid="sagadyssey")
public final class ChurchLifeCommand {
    @SubscribeEvent public static void register(RegisterCommandsEvent e){var root=Commands.literal("church");
        root.then(Commands.literal("here").executes(c->safe(c,()->{
            var p=c.getSource().getPlayerOrException();var d=ChurchLifeData.get(p.level().getServer());UUID person=ReligionService.currentCharacter(p);if(person==null){c.getSource().sendFailure(Component.literal("当前没有可用的存活人物身份。"));return 0;}long now=p.level().getGameTime();
            for(var t:ReligionData.get(p.level().getServer()).temples())if(ReligionService.near(p,t)){
                c.getSource().sendSuccess(()->Component.literal(t.name()+"：本地公开日程与本人可查文书；目录不代表掌握全文。"),false);
                for(var a:d.activities())if(a.temple().equals(t.id())&&!a.stage().closed()&&a.invited().contains(person))c.getSource().sendSuccess(()->Component.literal("[同意参加 "+a.kind()+"] 时间 "+a.scheduled()+"–"+a.deadline()).withStyle(style->style.withClickEvent(new ClickEvent.SuggestCommand("/saga church join "+a.id()))),false);
                for(String r:ChurchLifeService.index(p.level().getServer(),t,p))c.getSource().sendSuccess(()->Component.literal(r),false);
            }return 1;})));
        root.then(Commands.literal("join").then(Commands.argument("activity",StringArgumentType.word()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();ChurchLifeService.consent(p.level().getServer(),uuid(c,"activity"),p);c.getSource().sendSuccess(()->Component.literal("已登记本人的同意；仍需实际到场，离开时不会被记为参加。"),false);return 1;}))));
        root.then(Commands.literal("read").then(Commands.argument("record",StringArgumentType.word()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();String text=ChurchLifeService.read(p.level().getServer(),uuid(c,"record"),p);c.getSource().sendSuccess(()->Component.literal(text),false);return 1;}))));
        root.then(Commands.literal("known").then(Commands.argument("temple",StringArgumentType.word()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();UUID person=ReligionService.currentCharacter(p);if(person==null){c.getSource().sendFailure(Component.literal("当前没有可用的存活人物身份。"));return 0;}int count=0;for(var b:KnowledgeStateData.get(p.level().getServer()).beliefsAbout(person,uuid(c,"temple")))if(b.key().predicate().startsWith("church.")){c.getSource().sendSuccess(()->Component.literal(b.displayValue()+"（来源="+b.sourceLabel()+"；时间="+b.lastConfirmedAt()+"；可信度="+b.confidence()+"）"),false);count++;}if(count==0)c.getSource().sendSuccess(()->Component.literal("本人尚无可确认的教会生活记录；后台目录不会代替亲历或查阅。"),false);return count;}))));
        root.then(Commands.literal("leave").then(Commands.argument("activity",StringArgumentType.word()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();var d=ChurchLifeData.get(p.level().getServer());d.put(d.activity(uuid(c,"activity")).decline(ReligionService.character(p)));c.getSource().sendSuccess(()->Component.literal("本人已撤回同意；不会继续被算作参加者。"),false);return 1;}))));
        root.then(Commands.literal("complain").then(Commands.argument("record",StringArgumentType.word()).then(Commands.argument("forum",StringArgumentType.word()).then(Commands.argument("allegation",StringArgumentType.greedyString()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();var v=ChurchLifeService.complain(p.level().getServer(),p,uuid(c,"record"),uuid(c,"forum"),StringArgumentType.getString(c,"allegation"));c.getSource().sendSuccess(()->Component.literal("本地申诉已立案 "+v.id()+"；文书是可质疑证据，不等于有罪判决。"),false);return 1;}))))));
        root.then(Commands.literal("catalogue").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("temple",StringArgumentType.word()).then(Commands.argument("slot",IntegerArgumentType.integer(0,26)).then(Commands.argument("access",StringArgumentType.word()).executes(c->safe(c,()->{var s=c.getSource().getServer();var r=ChurchLifeService.catalogue(s,temple(c),IntegerArgumentType.getInteger(c,"slot"),ChurchRecord.Access.valueOf(StringArgumentType.getString(c,"access")));c.getSource().sendSuccess(()->Component.literal("真实成书登记 "+r.id()+"；未生成教材、赋予知识或验证内容为真"),false);return 1;}))))));
        var duration=Commands.argument("duration",IntegerArgumentType.integer(20,24000)).executes(c->safe(c,()->{
            var s=c.getSource().getServer();var entities=EntityArgument.getEntities(c,"participants");var people=new ArrayList<UUID>();for(var entity:entities){if(!(entity instanceof net.minecraft.world.entity.LivingEntity l))throw new IllegalArgumentException("participants must be living characters");people.add(ReligionService.character(l));}
            long now=s.overworld().getGameTime();var a=ChurchLifeService.schedule(s,UUID.randomUUID(),temple(c),ChurchActivity.Kind.valueOf(StringArgumentType.getString(c,"kind")),BlockPosArgument.getLoadedBlockPos(c,"venue"),optionalUuid(c,"subject"),optionalUuid(c,"source"),people,IntegerArgumentType.getInteger(c,"minimum"),now+IntegerArgumentType.getInteger(c,"delay"),now+IntegerArgumentType.getInteger(c,"delay")+IntegerArgumentType.getInteger(c,"window"),IntegerArgumentType.getInteger(c,"duration"));
            c.getSource().sendSuccess(()->Component.literal("测试者创建邀请 "+a.id()+"；参与者尚未同意，不把后台设定记成玩家知识"),false);return 1;}));
        root.then(Commands.literal("schedule").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("temple",StringArgumentType.word()).then(Commands.argument("kind",StringArgumentType.word()).then(Commands.argument("venue",BlockPosArgument.blockPos()).then(Commands.argument("subject",StringArgumentType.word()).then(Commands.argument("source",StringArgumentType.word()).then(Commands.argument("participants",EntityArgument.entities()).then(Commands.argument("minimum",IntegerArgumentType.integer(0,16)).then(Commands.argument("delay",IntegerArgumentType.integer(0,168000)).then(Commands.argument("window",IntegerArgumentType.integer(200,24000)).then(duration)))))))))));
        root.then(Commands.literal("npc-consent").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("activity",StringArgumentType.word()).then(Commands.argument("npc",EntityArgument.entity()).executes(c->safe(c,()->{if(!(EntityArgument.getEntity(c,"npc") instanceof NpcBase n))throw new IllegalArgumentException("只允许测试者显式设置 NPC 同意，不能替玩家签名");ChurchLifeService.consent(MinecraftApi.server(n),uuid(c,"activity"),n);return 1;})))));
        root.then(Commands.literal("cancel").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("activity",StringArgumentType.word()).executes(c->safe(c,()->{var s=c.getSource().getServer();ChurchLifeService.cancel(s,ChurchLifeData.get(s).activity(uuid(c,"activity")),"测试者明确取消原活动");return 1;}))));
        root.then(Commands.literal("demo").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("temple",StringArgumentType.word()).executes(c->safe(c,()->{String text=ChurchLifeClientFixture.prepare(c.getSource().getPlayerOrException(),temple(c));c.getSource().sendSuccess(()->Component.literal(text),false);return 1;}))));
        root.then(Commands.literal("demo-status").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("temple",StringArgumentType.word()).executes(c->safe(c,()->{for(var text:ChurchLifeClientFixture.status(c.getSource().getPlayerOrException(),temple(c)))c.getSource().sendSuccess(()->Component.literal(text),false);return 1;}))));
        root.then(Commands.literal("death-report").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("npc",EntityArgument.entity()).then(Commands.argument("subject",StringArgumentType.word()).then(Commands.argument("statement",StringArgumentType.greedyString()).executes(c->safe(c,()->{if(!(EntityArgument.getEntity(c,"npc") instanceof NpcBase n))throw new IllegalArgumentException("真实听闻者需要 NPC");KnowledgeStateData.get(MinecraftApi.server(n)).testimony(n.getCharacterId(),com.jgeted.sagadyssey.worldsim.transfer.ContainerIds.named("explicit-test-witness"),new FactKey(uuid(c,"subject"),"church.death_report",""),StringArgumentType.getString(c,"statement"),PrecisionBand.CATEGORY,.6,n.level().getGameTime(),0,DisclosurePolicy.PRIVATE);return 1;}))))));
        root.then(Commands.literal("compact").then(Commands.argument("temple",StringArgumentType.word()).then(Commands.argument("type",StringArgumentType.word()).then(Commands.argument("partner",StringArgumentType.word()).then(Commands.argument("ticks",IntegerArgumentType.integer(200,168000)).then(Commands.argument("terms",StringArgumentType.greedyString()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();var partner=new com.jgeted.sagadyssey.worldsim.rights.SubjectRef(com.jgeted.sagadyssey.worldsim.rights.SubjectRef.SubjectType.valueOf(StringArgumentType.getString(c,"type")),uuid(c,"partner"));var v=ChurchLifeService.propose(p.level().getServer(),UUID.randomUUID(),temple(c),partner,p,p.level().getGameTime()+IntegerArgumentType.getInteger(c,"ticks"),StringArgumentType.getString(c,"terms"));c.getSource().sendSuccess(()->Component.literal("具体地方协定草案 "+v.id()+"；双方须分别签署，未改变阵营声望或转移物资"),false);return 1;}))))))));
        root.then(Commands.literal("sign").then(Commands.argument("compact",StringArgumentType.word()).then(Commands.argument("church",BoolArgumentType.bool()).executes(c->safe(c,()->{var p=c.getSource().getPlayerOrException();var v=ChurchLifeService.sign(p.level().getServer(),uuid(c,"compact"),p,BoolArgumentType.getBool(c,"church"));c.getSource().sendSuccess(()->Component.literal("本人签署记录已保存；双方均签署="+v.active(p.level().getGameTime())),false);return 1;})))));
        root.then(Commands.literal("calendar").requires(s->MinecraftApi.hasPermission(s, 2)).then(Commands.argument("temple",StringArgumentType.word()).then(Commands.argument("participants",EntityArgument.entities()).then(Commands.argument("interval",IntegerArgumentType.integer(200,168000)).then(Commands.argument("count",IntegerArgumentType.integer(1,14)).executes(c->safe(c,()->{var s=c.getSource().getServer();var t=temple(c);var people=new ArrayList<UUID>();for(var x:EntityArgument.getEntities(c,"participants")){if(!(x instanceof net.minecraft.world.entity.LivingEntity l))throw new IllegalArgumentException("living participants required");people.add(ReligionService.character(l));}var v=new ChurchLifeData.Calendar(UUID.randomUUID(),t.id(),t.counter(),people,1,IntegerArgumentType.getInteger(c,"interval"),s.overworld().getGameTime()+40,0,IntegerArgumentType.getInteger(c,"count"));ChurchLifeData.get(s).put(v);c.getSource().sendSuccess(()->Component.literal("本地仪式日程 "+v.id()+"；每次单独邀请、核验同意和到场，最多 14 次后需重新安排"),false);return 1;})))))));
        root.then(Commands.literal("audit").requires(s->MinecraftApi.hasPermission(s, 2)).executes(c->safe(c,()->{var d=ChurchLifeData.get(c.getSource().getServer());for(var a:d.activities())c.getSource().sendSuccess(()->Component.literal("活动 "+a.id()+" "+a.kind()+" "+a.stage()+" host="+a.host()+" consent="+a.consent().size()+" work="+a.work()+" retry="+a.retryAt()+" reason="+a.detail()),false);for(var r:d.records())c.getSource().sendSuccess(()->Component.literal("文书 "+r.id()+" "+r.title()+" access="+r.access()+" author="+r.author()+" custodian="+r.custodian()+" time="+r.authoredAt()+" source="+r.source()+" confidence="+r.confidence()+"；后台默认不输出私密正文"),false);return 1;})));
        var spoken = Commands.argument("language", StringArgumentType.word()).executes(c -> safe(c, () -> {
            var reader = c.getSource().getPlayerOrException();
            if (!(EntityArgument.getEntity(c, "listener") instanceof net.minecraft.world.entity.LivingEntity listener))
                throw new IllegalArgumentException("需要在场的听者");
            var language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            String text = ChurchLifeService.readAloud(c.getSource().getServer(), uuid(c, "record"), reader, listener, language);
            if (listener instanceof net.minecraft.server.level.ServerPlayer player) {
                player.sendSystemMessage(Component.literal(text));
            }
            c.getSource().sendSuccess(() -> Component.literal("听者已听到本次代读。"), false);
            return 1;
        }));
        root.then(Commands.literal("read-aloud").then(Commands.argument("record", StringArgumentType.word())
                .then(Commands.argument("listener", EntityArgument.entity()).then(spoken))));

        var readingLanguage = Commands.argument("language", StringArgumentType.word()).suggests((c, builder) -> {
            for (var language : Language.values()) {
                if (language.name().toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase()))
                    builder.suggest(language.name());
            }
            return builder.buildFuture();
        }).executes(c -> safe(c, () -> {
            var requester = c.getSource().getPlayerOrException();
            if (!(EntityArgument.getEntity(c, "scribe") instanceof NpcBase scribe))
                throw new IllegalArgumentException("需要在场的书记");
            Language language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            var server = c.getSource().getServer();
            var order = ReadingOrders.get(server).quote(requester, uuid(c, "record"), scribe, language);
            var document = ChurchLifeData.get(server).record(order.document());
            c.getSource().sendSuccess(() -> Component.literal("《" + document.title() + "》 · ")
                    .append(scribe.getDisplayName()).append(" · " + document.language() + " → " + order.spoken()
                            + " · 报价一游戏日内有效"), false);
            showReadingOrder(c, order);
            return 1;
        }));
        root.then(Commands.literal("request-reading").then(Commands.argument("record", StringArgumentType.word())
                .then(nearbyEstateActor("scribe").then(readingLanguage))));
        root.then(Commands.literal("reading-fee").then(nearbyEstateTemple().then(Commands.argument("emeralds",
                IntegerArgumentType.integer(0, 64)).executes(c -> safe(c, () -> {
                    ReadingOrders.get(c.getSource().getServer()).setFee(temple(c), c.getSource().getPlayerOrException(),
                            IntegerArgumentType.getInteger(c, "emeralds"));
                    c.getSource().sendSuccess(() -> Component.literal("已更新以后委托的库藏代读费用"), false);
                    return 1;
                })))));
        root.then(Commands.literal("my-readings").executes(c -> safe(c, () -> {
            var orders = ReadingOrders.get(c.getSource().getServer()).mine(c.getSource().getPlayerOrException());
            if (orders.isEmpty()) c.getSource().sendSuccess(() -> Component.literal("没有本人的代读委托"), false);
            for (var order : orders) showReadingOrder(c, order);
            return 1;
        })));
        root.then(Commands.literal("confirm-reading").then(Commands.argument("order", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    var requester = c.getSource().getPlayerOrException();
                    var reading = ReadingOrders.get(c.getSource().getServer()).confirm(requester, uuid(c, "order"));
                    if (reading.reader() != null) requester.sendSystemMessage(Component.translatable("church.sagadyssey.book.reading",
                            reading.reader().getDisplayName(), reading.text()));
                    c.getSource().sendSuccess(() -> Component.literal("代读回执 " + reading.receipt()), false);
                    return 1;
                }))));
        root.then(Commands.literal("cancel-reading").then(Commands.argument("order", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    ReadingOrders.get(c.getSource().getServer()).cancel(c.getSource().getPlayerOrException(), uuid(c, "order"));
                    c.getSource().sendSuccess(() -> Component.literal("已撤回本人的代读委托"), false);
                    return 1;
                }))));

        var announcementLanguage = Commands.argument("language", StringArgumentType.word()).executes(c -> safe(c, () -> {
            var speaker = c.getSource().getPlayerOrException();
            Language language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            int heard = ChurchLifeService.announce(c.getSource().getServer(), uuid(c, "record"), speaker, language);
            c.getSource().sendSuccess(() -> Component.literal("实际听懂本次公告的人数 " + heard), false);
            return heard;
        }));
        root.then(Commands.literal("announce").then(Commands.argument("record", StringArgumentType.word())
                .then(announcementLanguage)));
        root.then(Commands.literal("check-archive").then(Commands.argument("record", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    boolean found = ChurchLifeService.checkPublicArchive(c.getSource().getServer(), uuid(c, "record"),
                            c.getSource().getPlayerOrException());
                    c.getSource().sendSuccess(() -> Component.literal(found ? "已核实这份文书在库。" : "这次没有找到文书，原因仍待核对。"), false);
                    return 1;
                }))));
        var delay = Commands.argument("ticks", IntegerArgumentType.integer(200, 168_000)).executes(c -> safe(c, () -> {
            var changed = ChurchLifeService.postpone(c.getSource().getServer(), uuid(c, "activity"),
                    c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "ticks"));
            c.getSource().sendSuccess(() -> Component.literal("事务已改期。原受邀者需要重新确认 " + changed.id()), false);
            return 1;
        }));
        root.then(Commands.literal("postpone").then(Commands.argument("activity", StringArgumentType.word()).then(delay)));
        var graduate = Commands.argument("student", EntityArgument.entity()).executes(c -> safe(c, () -> {
            var author = c.getSource().getPlayerOrException();
            UUID certifier = ReligionService.currentCharacter(author);
            if (certifier == null || !(EntityArgument.getEntity(c, "student") instanceof net.minecraft.world.entity.LivingEntity learner))
                throw new IllegalArgumentException("需要有权的签发者和在场学徒");
            UUID student = ReligionService.currentCharacter(learner);
            if (student == null || author.distanceToSqr(learner) > 36 || !author.hasLineOfSight(learner))
                throw new IllegalArgumentException("需要有权的签发者和在场学徒");
            var qualification = com.jgeted.sagadyssey.social.guild.GuildService.certifyScribeApprentice(
                    c.getSource().getServer(), uuid(c, "guild"), certifier, student, uuid(c, "lesson"),
                    author.level().getGameTime());
            c.getSource().sendSuccess(() -> Component.literal("已核对并登记书记学徒凭据 " + qualification.id()), false);
            return 1;
        }));
        root.then(Commands.literal("certify-apprentice").then(Commands.argument("guild", StringArgumentType.word())
                .then(Commands.argument("lesson", StringArgumentType.word()).then(graduate))));

        var statement = Commands.argument("statement", StringArgumentType.greedyString()).executes(c -> safe(c, () -> {
            var author = c.getSource().getPlayerOrException();
            if (!(EntityArgument.getEntity(c, "scribe") instanceof NpcBase scribe))
                throw new IllegalArgumentException("需要在场的书记");
            Language language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            var draft = ChurchLifeService.dictate(c.getSource().getServer(), temple(c), author, scribe, language,
                    StringArgumentType.getString(c, "title"), StringArgumentType.getString(c, "statement"));
            int price = DictationFees.quoted(c.getSource().getServer(), draft.id());
            c.getSource().sendSuccess(() -> Component.literal(draft.title() + "：" + draft.text()
                    + "\n成书费用 " + price + " 颗绿宝石。核对后输入 /saga church confirm-dictation " + draft.id()), false);
            return 1;
        }));
        root.then(Commands.literal("dictate").then(Commands.argument("temple", StringArgumentType.word())
                .then(Commands.argument("scribe", EntityArgument.entity())
                        .then(Commands.argument("language", StringArgumentType.word())
                                .then(Commands.argument("title", StringArgumentType.string()).then(statement))))));
        root.then(Commands.literal("confirm-dictation").then(Commands.argument("record", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    UUID draft = uuid(c, "record");
                    var activity = ChurchLifeService.confirmDictation(c.getSource().getServer(), draft,
                            c.getSource().getPlayerOrException());
                    c.getSource().sendSuccess(() -> Component.literal("草案已确认，书记会依实际材料和排班制作 " + activity.id()
                            + "\n完成后到财库输入 /saga church collect-dictation " + draft), false);
                    return 1;
                }))));

        var fee = Commands.argument("emeralds", IntegerArgumentType.integer(0, 64)).executes(c -> safe(c, () -> {
            DictationFees.setRate(c.getSource().getServer(), temple(c), c.getSource().getPlayerOrException(),
                    IntegerArgumentType.getInteger(c, "emeralds"));
            c.getSource().sendSuccess(() -> Component.literal("新口述委托的费用已登记。"), false);
            return 1;
        }));
        root.then(Commands.literal("dictation-fee").then(Commands.argument("temple", StringArgumentType.word()).then(fee)));
        root.then(Commands.literal("collect-dictation").then(Commands.argument("record", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    var receipt = DictationFees.collect(c.getSource().getServer(), uuid(c, "record"),
                            c.getSource().getPlayerOrException());
                    c.getSource().sendSuccess(() -> Component.literal("成书交付回执 " + receipt.transferId()), false);
                    return 1;
                }))));
        var officiant = Commands.argument("officiant", EntityArgument.entity()).executes(c -> safe(c, () -> {
            if (!(EntityArgument.getEntity(c, "officiant") instanceof NpcBase clergy))
                throw new IllegalArgumentException("需要实际在场的教区主持者");
            var activity = ChurchLifeService.requestFuneral(c.getSource().getServer(), temple(c),
                    c.getSource().getPlayerOrException(), uuid(c, "deceased"), clergy);
            c.getSource().sendSuccess(() -> Component.literal("丧礼邀请 " + activity.id() + "。同户者可在教堂用 /saga church here 查看并确认。"), false);
            return 1;
        }));
        root.then(Commands.literal("funeral").then(Commands.argument("temple", StringArgumentType.word())
                .then(Commands.argument("deceased", StringArgumentType.word()).then(officiant))));
        var notifyRelative = Commands.argument("relative", EntityArgument.entity()).executes(c -> safe(c, () -> {
            if (!(EntityArgument.getEntity(c, "relative") instanceof net.minecraft.world.entity.LivingEntity relative))
                throw new IllegalArgumentException("需要在场的同户者");
            boolean delivered = com.jgeted.sagadyssey.social.household.HouseholdBereavement.notify(
                    c.getSource().getPlayerOrException(), relative, uuid(c, "deceased"));
            c.getSource().sendSuccess(() -> Component.translatable(delivered
                    ? "church.sagadyssey.death_notice.delivered" : "church.sagadyssey.death_notice.already_known"), false);
            if (delivered && relative instanceof net.minecraft.server.level.ServerPlayer listener) {
                var deceased = com.jgeted.sagadyssey.social.character.CharacterRegistryData.get(c.getSource().getServer())
                        .byId(uuid(c, "deceased"));
                listener.sendSystemMessage(Component.translatable("church.sagadyssey.death_notice.received", deceased.name()));
            }
            return 1;
        }));
        root.then(Commands.literal("notify-death").then(Commands.argument("deceased", StringArgumentType.word())
                .then(notifyRelative)));
        root.then(Commands.literal("known-deaths").executes(c -> safe(c, () -> {
            var player = c.getSource().getPlayerOrException();
            var person = ReligionService.currentCharacter(player);
            var reports = com.jgeted.sagadyssey.social.household.HouseholdBereavement.knownDeaths(
                    player.level().getServer(), person, player.level().getGameTime());
            if (reports.isEmpty()) c.getSource().sendSuccess(
                    () -> Component.translatable("church.sagadyssey.death_notice.none"), false);
            for (var report : reports) c.getSource().sendSuccess(
                    () -> Component.translatable("church.sagadyssey.death_notice.entry", report.name(), report.id().toString())
                            .withStyle(style -> style.withClickEvent(new ClickEvent.CopyToClipboard(report.id().toString()))), false);
            return reports.size();
        })));
        var aidQuantity = Commands.argument("quantity", IntegerArgumentType.integer(1, 64)).executes(c -> safe(c, () -> {
            var aid = ChurchLifeService.requestBereavementAid(c.getSource().getServer(), temple(c),
                    c.getSource().getPlayerOrException(), uuid(c, "deceased"), IntegerArgumentType.getInteger(c, "quantity"));
            c.getSource().sendSuccess(() -> Component.literal("本人临时口粮申请 " + aid.id() + "，等待教区人员审核和交付。"), false);
            return 1;
        }));
        root.then(Commands.literal("bereavement-aid").then(Commands.argument("temple", StringArgumentType.word())
                .then(Commands.argument("deceased", StringArgumentType.word()).then(aidQuantity))));

        var writing = Commands.argument("write", IntegerArgumentType.integer(0, 3)).executes(c -> safe(c, () -> {
            if (!(EntityArgument.getEntity(c, "person") instanceof net.minecraft.world.entity.LivingEntity living))
                throw new IllegalArgumentException("需要有效人物");
            UUID person = ReligionService.currentCharacter(living);
            if (person == null) throw new IllegalArgumentException("需要有效人物");
            Language language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            SocialLanguageData.get(c.getSource().getServer()).set(person, language, new SocialLanguageData.Skills(
                    IntegerArgumentType.getInteger(c, "listen"), IntegerArgumentType.getInteger(c, "speak"),
                    IntegerArgumentType.getInteger(c, "read"), IntegerArgumentType.getInteger(c, "write")));
            c.getSource().sendSuccess(() -> Component.literal("已登记此人物的听说读写能力。"), false);
            return 1;
        }));
        var reading = Commands.argument("read", IntegerArgumentType.integer(0, 3)).then(writing);
        var speaking = Commands.argument("speak", IntegerArgumentType.integer(0, 3)).then(reading);
        var listening = Commands.argument("listen", IntegerArgumentType.integer(0, 3)).then(speaking);
        root.then(Commands.literal("language").requires(source -> MinecraftApi.hasPermission(source, 2))
                .then(Commands.argument("person", EntityArgument.entity())
                        .then(Commands.argument("language", StringArgumentType.word()).then(listening))));

        var documentLanguage = Commands.argument("language", StringArgumentType.word()).executes(c -> safe(c, () -> {
            var language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            var access = ChurchRecord.Access.valueOf(StringArgumentType.getString(c, "access"));
            var record = ChurchLifeService.catalogue(c.getSource().getServer(), temple(c),
                    IntegerArgumentType.getInteger(c, "slot"), access, language);
            c.getSource().sendSuccess(() -> Component.literal("文书已登记 " + record.id()), false);
            return 1;
        }));
        root.then(Commands.literal("catalogue-language").requires(source -> MinecraftApi.hasPermission(source, 2))
                .then(Commands.argument("temple", StringArgumentType.word())
                        .then(Commands.argument("slot", IntegerArgumentType.integer(0, 26))
                                .then(Commands.argument("access", StringArgumentType.word()).then(documentLanguage)))));
        var translationText = Commands.argument("text", StringArgumentType.greedyString()).executes(c -> safe(c, () -> {
            Language language = Language.valueOf(StringArgumentType.getString(c, "language").toUpperCase(Locale.ROOT));
            ChurchTranslations.register(c.getSource().getPlayerOrException(), uuid(c, "record"), language,
                    new ChurchTranslations.Text(StringArgumentType.getString(c, "title"), StringArgumentType.getString(c, "text")));
            c.getSource().sendSuccess(() -> Component.literal("译文已登记，可按所选语言申请代读。"), false);
            return 1;
        }));
        root.then(Commands.literal("register-translation").then(Commands.argument("record", StringArgumentType.word())
                .then(Commands.argument("language", StringArgumentType.word())
                        .then(Commands.argument("title", StringArgumentType.string()).then(translationText)))));
        root.then(testament());
        root.then(intestate());
        e.getDispatcher().register(Commands.literal("saga").then(root));}

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> intestate() {
        var root = Commands.literal("intestate");
        var companion = nearbyEstateActor("heir").executes(c -> safe(c, () -> {
            IntestateEstateService.accompany(temple(c), uuid(c, "deceased"), living(c, "heir"), c.getSource().getPlayerOrException());
            c.getSource().sendSuccess(() -> Component.literal("继承人将步行前往办理地点。请在附近同行。"), false);
            return 1;
        }));
        root.then(Commands.literal("accompany").then(nearbyEstateTemple(256)
                .then(Commands.argument("deceased", StringArgumentType.word()).then(companion))));
        root.then(Commands.literal("verify").then(nearbyEstateTemple()
                .then(Commands.argument("deceased", StringArgumentType.word())
                        .then(nearbyEstateActor("clerk").executes(c -> safe(c, () -> {
                            IntestateEstateService.verify(temple(c), uuid(c, "deceased"),
                                    c.getSource().getPlayerOrException(), living(c, "clerk"));
                            c.getSource().sendSuccess(() -> Component.literal("教区已核验。请到死者原私仓用 /saga church intestate collect 领取。"), false);
                            return 1;
                        }))))));
        root.then(Commands.literal("collect").then(Commands.argument("deceased", StringArgumentType.word())
                .executes(c -> safe(c, () -> {
                    var receipt = IntestateEstateService.collect(uuid(c, "deceased"), c.getSource().getPlayerOrException());
                    c.getSource().sendSuccess(() -> Component.literal("原私仓动产交付回执 " + receipt), false);
                    return 1;
                }))));
        var clerk = nearbyEstateActor("clerk").executes(c -> safe(c, () -> {
            IntestateEstateService.verifyFor(temple(c), uuid(c, "deceased"), living(c, "heir"),
                    living(c, "clerk"), c.getSource().getPlayerOrException());
            c.getSource().sendSuccess(() -> Component.literal("教区已核验。请与继承人同往原私仓，用 /saga church intestate collect-for 办理交付。"), false);
            return 1;
        }));
        root.then(Commands.literal("verify-for").then(nearbyEstateTemple()
                .then(Commands.argument("deceased", StringArgumentType.word())
                        .then(nearbyEstateActor("heir").then(clerk)))));
        var heir = nearbyEstateActor("heir").executes(c -> safe(c, () -> {
            var receipt = IntestateEstateService.collectFor(uuid(c, "deceased"), living(c, "heir"),
                    c.getSource().getPlayerOrException());
            c.getSource().sendSuccess(() -> Component.literal("已向原继承人交付私仓动产。回执 " + receipt), false);
            return 1;
        }));
        root.then(Commands.literal("collect-for").then(Commands.argument("deceased", StringArgumentType.word()).then(heir)));
        var divide = Commands.literal("divide");
        for (String action : List.of("review", "confirm")) {
            boolean accept = action.equals("confirm");
            divide.then(Commands.literal(action).then(nearbyEstateTemple()
                    .then(Commands.argument("deceased", StringArgumentType.word())
                            .then(nearbyEstateActor("clerk").executes(c -> safe(c, () -> reviewDivision(c, false, accept)))))));
            divide.then(Commands.literal(action + "-for").then(nearbyEstateTemple()
                    .then(Commands.argument("deceased", StringArgumentType.word())
                            .then(nearbyEstateActor("heir")
                                    .then(nearbyEstateActor("clerk").executes(c -> safe(c, () -> reviewDivision(c, true, accept))))))));
        }
        divide.then(Commands.literal("collect").then(Commands.argument("deceased", StringArgumentType.word())
                .executes(c -> safe(c, () -> deliverDivision(c, false)))));
        divide.then(Commands.literal("withdraw").then(nearbyEstateTemple()
                .then(Commands.argument("deceased", StringArgumentType.word())
                        .then(nearbyEstateActor("clerk").executes(c -> safe(c, () -> {
                            IntestateDivision.withdraw(temple(c), uuid(c, "deceased"), c.getSource().getPlayerOrException(), living(c, "clerk"));
                            c.getSource().sendSuccess(() -> Component.literal("已撤回本人确认。分产将等待各方再次确认。"), false);
                            return 1;
                        }))))));
        divide.then(Commands.literal("collect-for").then(Commands.argument("deceased", StringArgumentType.word())
                .then(nearbyEstateActor("heir").executes(c -> safe(c, () -> deliverDivision(c, true))))));
        root.then(divide);
        return root;
    }

    private static int reviewDivision(CommandContext<CommandSourceStack> context, boolean accompanied, boolean accept)
            throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        var heir = accompanied ? living(context, "heir") : player;
        var clerk = living(context, "clerk");
        var temple = temple(context);
        UUID deceased = uuid(context, "deceased");
        var review = IntestateDivision.review(temple, deceased, heir, clerk, accompanied ? player : null, accept);
        var details = Component.literal(accept ? "已登记此份确认。 " : "这一份包含 ");
        if (review.items().isEmpty()) details.append("没有可分配的实物");
        for (int i = 0; i < review.items().size(); i++) {
            if (i > 0) details.append("、");
            details.append(review.items().get(i));
        }
        context.getSource().sendSuccess(() -> details, false);
        if (review.receipt() != null) {
            context.getSource().sendSuccess(() -> Component.literal("这份遗产已交付。原回执 " + review.receipt()), false);
            return 1;
        }
        if (review.store() != null)
            context.getSource().sendSuccess(() -> Component.literal("全部份额已确认。请各方到原私仓 " + review.store().toShortString()), false);
        if (!accept) {
            String command = "/saga church intestate divide " + (accompanied ? "confirm-for " : "confirm ")
                    + temple.id() + " " + deceased + " " + (accompanied ? heir.getUUID() + " " : "") + clerk.getUUID();
            context.getSource().sendSuccess(() -> Component.literal("[确认这份分配]")
                    .withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand(command))), false);
        }
        return 1;
    }

    private static int deliverDivision(CommandContext<CommandSourceStack> context, boolean accompanied) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        UUID receipt = IntestateDivision.deliver(uuid(context, "deceased"), accompanied ? living(context, "heir") : player,
                accompanied ? player : null);
        context.getSource().sendSuccess(() -> Component.literal("分产已一次交付。回执 " + receipt), false);
        return 1;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> nearbyEstateTemple() {
        return nearbyEstateTemple(64);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> nearbyEstateTemple(int reach) {
        return Commands.argument("temple", StringArgumentType.word()).suggests((context, builder) -> {
            if (context.getSource().getEntity() instanceof ServerPlayer player) {
                for (var temple : ReligionData.get(context.getSource().getServer()).temples()) {
                    if (player.level().dimension().identifier().toString().equals(temple.alms().dimension())
                            && player.distanceToSqr(temple.counter().getCenter()) <= reach * reach
                            && temple.id().toString().startsWith(builder.getRemainingLowerCase()))
                        builder.suggest(temple.id().toString(), Component.literal(temple.name()));
                }
            }
            return builder.buildFuture();
        });
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ?> nearbyEstateActor(String name) {
        return Commands.argument(name, EntityArgument.entity()).suggests((context, builder) -> {
            if (context.getSource().getEntity() instanceof ServerPlayer player) {
                for (LivingEntity actor : player.level().getEntitiesOfClass(NpcBase.class, player.getBoundingBox().inflate(4),
                        npc -> npc.isAlive() && npc.distanceToSqr(player) <= 16 && player.hasLineOfSight(npc))) {
                    String uuid = actor.getUUID().toString();
                    if (uuid.startsWith(builder.getRemainingLowerCase())) builder.suggest(uuid, actor.getDisplayName());
                }
                if (name.equals("representative")) {
                    for (var other : player.level().players()) {
                        String username = other.getGameProfile().name();
                        if (other != player && other.isAlive() && !other.isSpectator() && other.distanceToSqr(player) <= 16
                                && player.hasLineOfSight(other) && username.toLowerCase(Locale.ROOT).startsWith(builder.getRemainingLowerCase()))
                            builder.suggest(username, other.getDisplayName());
                    }
                }
            }
            return builder.buildFuture();
        });
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> testament() {
        var clerkForDeposit = Commands.argument("clerk", EntityArgument.entity())
                .then(Commands.argument("executor", EntityArgument.entity())
                        .then(Commands.argument("beneficiary", EntityArgument.entity())
                                .then(Commands.argument("quantity", IntegerArgumentType.integer(1, 99))
                                        .executes(c -> safe(c, () -> {
                                            var player = c.getSource().getPlayerOrException();
                                            UUID id = TestamentService.deposit(temple(c), player, living(c, "clerk"),
                                                    living(c, "executor"), living(c, "beneficiary"),
                                                    player.getMainHandItem(), IntegerArgumentType.getInteger(c, "quantity"));
                                            c.getSource().sendSuccess(() -> Component.literal("遗嘱原物已交存。点击复制编号 " + id)
                                                    .withStyle(style -> style.withClickEvent(new ClickEvent.CopyToClipboard(id.toString()))), false);
                                            return 1;
                                        })))));
        var root = Commands.literal("testament");
        root.then(Commands.literal("mine").executes(c -> safe(c, () -> {
            var deeds = TestamentService.knownDeeds(c.getSource().getServer(), c.getSource().getPlayerOrException());
            if (deeds.isEmpty()) c.getSource().sendSuccess(() -> Component.literal("你没有参与登记的遗嘱。"), false);
            for (var id : deeds) c.getSource().sendSuccess(() -> Component.literal("点击复制遗嘱编号 " + id)
                    .withStyle(style -> style.withClickEvent(new ClickEvent.CopyToClipboard(id.toString()))), false);
            return deeds.size();
        })));
        root.then(Commands.literal("deposit").then(Commands.argument("temple", StringArgumentType.word()).then(clerkForDeposit)));
        root.then(Commands.literal("verify").then(Commands.argument("deed", StringArgumentType.word())
                .then(Commands.argument("clerk", EntityArgument.entity()).executes(c -> safe(c, () -> {
                    TestamentService.verify(uuid(c, "deed"), c.getSource().getPlayerOrException(), living(c, "clerk"));
                    c.getSource().sendSuccess(() -> Component.literal("教区已核验这份遗嘱。可先用 /saga church testament debts 核对未结债务。"), false);
                    return 1;
                })))));
        root.then(Commands.literal("debts").then(Commands.argument("deed", StringArgumentType.word())
                .then(Commands.argument("clerk", EntityArgument.entity()).executes(c -> safe(c, () -> {
                    var debts = TestamentService.debts(uuid(c, "deed"), c.getSource().getPlayerOrException(), living(c, "clerk"));
                    if (debts.isEmpty()) c.getSource().sendSuccess(() -> Component.literal("账本没有登记在原人物名下的未结债务。"), false);
                    for (var debt : debts) c.getSource().sendSuccess(() -> Component.literal(debt), false);
                    return 1;
                })))));
        var debtKind = Commands.argument("kind", StringArgumentType.word()).suggests((context, builder) -> {
            String prefix = builder.getRemainingLowerCase();
            for (String kind : List.of("emerald", "goods")) if (kind.startsWith(prefix)) builder.suggest(kind);
            return builder.buildFuture();
        }).then(Commands.argument("agreement", StringArgumentType.word())
                .then(Commands.argument("creditor", EntityArgument.entity())
                        .then(Commands.argument("clerk", EntityArgument.entity()).executes(c -> safe(c, () -> {
                            var kind = com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.Kind.valueOf(
                                    StringArgumentType.getString(c, "kind").toUpperCase(Locale.ROOT));
                            var receipt = TestamentService.repay(uuid(c, "deed"), kind, uuid(c, "agreement"),
                                    c.getSource().getPlayerOrException(), living(c, "creditor"), living(c, "clerk"));
                            c.getSource().sendSuccess(() -> Component.literal("遗产还款回执 " + receipt), false);
                            return 1;
                        })))));
        root.then(Commands.literal("repay").then(Commands.argument("deed", StringArgumentType.word()).then(debtKind)));
        var treasuryPosition = Commands.argument("treasury", BlockPosArgument.blockPos()).executes(c -> safe(c, () -> {
            var receipt = TestamentService.repayInstitution(uuid(c, "deed"), uuid(c, "agreement"),
                    c.getSource().getPlayerOrException(), living(c, "representative"), living(c, "clerk"),
                    BlockPosArgument.getLoadedBlockPos(c, "treasury"));
            c.getSource().sendSuccess(() -> Component.literal("机构财库收到遗产还款。回执 " + receipt), false);
            return 1;
        }));
        root.then(Commands.literal("repay-institution").then(Commands.argument("deed", StringArgumentType.word())
                .then(Commands.argument("agreement", StringArgumentType.word()).then(nearbyEstateActor("representative")
                        .then(nearbyEstateActor("clerk").then(treasuryPosition))))));
        root.then(Commands.literal("deliver").then(Commands.argument("deed", StringArgumentType.word())
                .then(Commands.argument("beneficiary", EntityArgument.entity())
                        .then(Commands.argument("clerk", EntityArgument.entity()).executes(c -> safe(c, () -> {
                            var receipt = TestamentService.deliver(uuid(c, "deed"), c.getSource().getPlayerOrException(),
                                    living(c, "beneficiary"), living(c, "clerk"));
                            c.getSource().sendSuccess(() -> Component.literal("遗赠交付回执 " + receipt), false);
                            return 1;
                        }))))));
        root.then(Commands.literal("withdraw").then(Commands.argument("deed", StringArgumentType.word())
                .then(Commands.argument("clerk", EntityArgument.entity()).executes(c -> safe(c, () -> {
                    var receipt = TestamentService.withdraw(uuid(c, "deed"), c.getSource().getPlayerOrException(), living(c, "clerk"));
                    c.getSource().sendSuccess(() -> Component.literal("本人已取回遗嘱原物。回执 " + receipt), false);
                    return 1;
                })))));
        root.then(Commands.literal("status").then(Commands.argument("deed", StringArgumentType.word()).executes(c -> safe(c, () -> {
            String status = TestamentService.status(c.getSource().getServer(), uuid(c, "deed"), c.getSource().getPlayerOrException());
            c.getSource().sendSuccess(() -> Component.literal(status), false);
            return 1;
        }))));
        return root;
    }

    private static net.minecraft.world.entity.LivingEntity living(CommandContext<CommandSourceStack> context, String name)
            throws CommandSyntaxException {
        if (EntityArgument.getEntity(context, name) instanceof net.minecraft.world.entity.LivingEntity entity) return entity;
        throw new IllegalArgumentException("请选择实际到场的人物");
    }
    private static UUID uuid(CommandContext<CommandSourceStack> c,String name){return UUID.fromString(StringArgumentType.getString(c,name));}
    private static UUID optionalUuid(CommandContext<CommandSourceStack> c,String name){return StringArgumentType.getString(c,name).equals("none")?null:uuid(c,name);}
    private static TempleRecord temple(CommandContext<CommandSourceStack> c){return ReligionData.get(c.getSource().getServer()).temple(uuid(c,"temple"));}
    @FunctionalInterface private interface Action{int run()throws CommandSyntaxException;}
    private static void showReadingOrder(CommandContext<CommandSourceStack> context, ReadingOrders.Order order) {
        if (order.completed()) {
            context.getSource().sendSuccess(() -> Component.literal("已代读 · " + order.emeralds()
                    + " 颗绿宝石 · 回执 " + order.receipt()), false);
            return;
        }
        context.getSource().sendSuccess(() -> Component.literal("委托 " + order.id() + " · " + order.emeralds()
                + " 颗绿宝石 ").append(Component.literal("[当面确认]").withStyle(style ->
                        style.withClickEvent(new ClickEvent.SuggestCommand("/saga church confirm-reading " + order.id())))), false);
    }

    private static int safe(CommandContext<CommandSourceStack> c,Action a)throws CommandSyntaxException{try{return a.run();}catch(RuntimeException ex){c.getSource().sendFailure(Component.literal("教会生活操作未完成："+ex.getMessage()));return 0;}}
}
