package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.language.SocialLanguageData.Language;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.TempleRecord;
import com.jgeted.sagadyssey.worldsim.NbtSavedData;
import com.jgeted.sagadyssey.worldsim.PersistentDataAccess;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.ExpectedRevision;
import com.jgeted.sagadyssey.worldsim.transfer.TransferEndpoint;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLedgerData;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferReceipt;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import com.jgeted.sagadyssey.worldsim.transfer.TransferService;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Private terms and fee evidence for commissioned readings at the original chapel. */
final class ReadingOrders extends NbtSavedData {
    private static final String NAME = "sagadyssey_church_reading_orders";
    private static final String EVIDENCE = "SagadysseyChurchReadingPayments";
    private static final ItemFingerprint EMERALD = new ItemFingerprint("minecraft:emerald", 0);
    private static final Factory<ReadingOrders> FACTORY = new Factory<>(ReadingOrders::new, ReadingOrders::load);
    private static final long OFFER_TICKS = 24_000;
    private final Map<UUID, Integer> fees = new LinkedHashMap<>();
    private final Map<UUID, Order> orders = new LinkedHashMap<>();

    record Order(UUID id, UUID document, UUID clerk, UUID listener, UUID treasury, Language spoken, int emeralds,
                 long expires, @Nullable TransferRequest payment, boolean completed) {
        Order {
            if (clerk.equals(listener) || emeralds < 0 || emeralds > 64 || expires < 0
                    || completed && emeralds > 0 && payment == null || payment != null && !matchesPayment(id, listener, treasury, emeralds, payment))
                throw new IllegalArgumentException("invalid reading order");
        }

        private static boolean matchesPayment(UUID order, UUID listener, UUID treasury, int amount, TransferRequest payment) {
            UUID wallet = ContainerIds.playerPersonal(listener);
            var endpoints = payment.expectedRevisions().stream().map(ExpectedRevision::containerId).toList();
            return amount > 0 && payment.intent() == TransferIntent.PAYMENT && payment.initiatedBy().equals(SubjectRef.character(listener))
                    && payment.legs().equals(List.of(new TransferLeg(wallet, treasury, EMERALD, amount)))
                    && payment.authority().equals("church-reading:" + order) && payment.sourceAuthorities().isEmpty()
                    && endpoints.size() == 2 && endpoints.contains(wallet) && endpoints.contains(treasury);
        }

        Order payment(@Nullable TransferRequest request) {
            return new Order(id, document, clerk, listener, treasury, spoken, emeralds, expires, request, completed);
        }

        Order delivered() { return new Order(id, document, clerk, listener, treasury, spoken, emeralds, expires, payment, true); }

        UUID receipt() { return payment == null ? id : payment.transferId(); }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.store("Id", UUIDUtil.CODEC, id);
            tag.store("Document", UUIDUtil.CODEC, document);
            tag.store("Clerk", UUIDUtil.CODEC, clerk);
            tag.store("Listener", UUIDUtil.CODEC, listener);
            tag.store("Treasury", UUIDUtil.CODEC, treasury);
            tag.putString("Spoken", spoken.name());
            tag.putInt("Emeralds", emeralds);
            tag.putLong("Expires", expires);
            tag.putBoolean("Completed", completed);
            if (payment != null) {
                tag.store("PaymentId", UUIDUtil.CODEC, payment.transferId());
                tag.put("Payment", payment.identity());
                tag.putLong("RequestedAt", payment.requestedAt());
            }
            return tag;
        }

        static Order load(CompoundTag tag) {
            if (tag.contains("Payment") != tag.contains("PaymentId")) throw new IllegalArgumentException("incomplete reading payment");
            return new Order(ChurchLifeData.uuid(tag, "Id"), ChurchLifeData.uuid(tag, "Document"),
                    ChurchLifeData.uuid(tag, "Clerk"), ChurchLifeData.uuid(tag, "Listener"), ChurchLifeData.uuid(tag, "Treasury"),
                    Language.valueOf(tag.getStringOr("Spoken", "")), tag.getIntOr("Emeralds", -1), tag.getLongOr("Expires", -1),
                    tag.contains("Payment") ? TransferRequest.fromIdentity(ChurchLifeData.uuid(tag, "PaymentId"),
                            tag.getCompoundOrEmpty("Payment"), tag.getLongOr("RequestedAt", -1)) : null,
                    tag.getBooleanOr("Completed", false));
        }
    }

    record Reading(UUID receipt, @Nullable NpcBase reader, @Nullable String text) {}

    static ReadingOrders get(MinecraftServer server) {
        return PersistentDataAccess.getOrCreate(server, FACTORY, NAME);
    }

    void setFee(TempleRecord temple, ServerPlayer manager, int emeralds) {
        var server = manager.level().getServer();
        if (emeralds < 0 || emeralds > 64) throw new IllegalArgumentException("代读费用须为 0 至 64 颗绿宝石");
        if (!ChurchLifeService.present(manager, temple, temple.counter())
                || !InstitutionData.get(server).authority(SubjectRef.character(person(manager)), temple.id(),
                        OfficeAuthority.MANAGE_TREASURY, server.overworld().getGameTime()).allowed())
            throw new IllegalStateException("须由在场的财库负责人登记代读费用");
        if (emeralds == 0) fees.remove(temple.id());
        else fees.put(temple.id(), emeralds);
        setDirty();
    }

    Order quote(ServerPlayer requester, UUID document, NpcBase clerk, Language spoken) {
        var server = requester.level().getServer();
        var original = ChurchLifeData.get(server).record(document);
        ChurchLifeService.validateClerkReading(server, original, clerk, requester, spoken);
        var listener = person(requester);
        long now = server.overworld().getGameTime();
        if (orders.values().removeIf(order -> !order.completed() && order.payment() == null && order.expires() <= now)) setDirty();
        for (var order : orders.values()) {
            if (!order.completed() && order.listener().equals(listener) && order.clerk().equals(clerk.getCharacterId())
                    && order.document().equals(document) && order.spoken() == spoken) return order;
        }
        if (orders.size() >= 4096) throw new IllegalStateException("代读委托簿已满，须先整理已有回执");
        var temple = ReligionData.get(server).temple(original.temple());
        int charge = original.physical() == null ? 0 : fees.getOrDefault(temple.id(), 0);
        var order = new Order(UUID.randomUUID(), document, clerk.getCharacterId(), listener,
                temple.treasury().containerId(), spoken, charge, now + OFFER_TICKS, null, false);
        put(order);
        return order;
    }

    List<Order> mine(ServerPlayer requester) {
        UUID listener = person(requester);
        long now = requester.level().getServer().overworld().getGameTime();
        return orders.values().stream().filter(order -> order.listener().equals(listener))
                .filter(order -> order.completed() || order.payment() != null || order.expires() > now).toList();
    }

    void cancel(ServerPlayer requester, UUID id) {
        var order = owned(requester, id);
        if (order.completed() || order.payment() != null) throw new IllegalStateException("原委托已有交接，无法撤回");
        orders.remove(id);
        setDirty();
    }

    Reading confirm(ServerPlayer requester, UUID id) {
        var order = owned(requester, id);
        var server = requester.level().getServer();
        long now = server.overworld().getGameTime();
        if (order.completed()) {
            if (order.payment() != null && !matchingReceipt(TransferLedgerData.get(server), order.payment()).successful())
                throw new IllegalStateException("原代读已登记，但付款回执须核对");
            return new Reading(order.receipt(), null, null);
        }
        if (order.payment() == null && order.expires() <= now) throw new IllegalStateException("原代读报价已过期");
        var original = ChurchLifeData.get(server).record(order.document());
        if (!(ReligionService.body(server, order.clerk()) instanceof NpcBase clerk))
            throw new IllegalStateException("请与原书记在原文书旁见面");
        ChurchLifeService.validateClerkReading(server, original, clerk, requester, order.spoken());
        if (order.emeralds() > 0) order = settle(requester, original, order, now);
        String text = ChurchLifeService.readAloud(server, order.document(), clerk, requester, order.spoken());
        put(order.delivered());
        return new Reading(order.receipt(), clerk, text);
    }

    private Order settle(ServerPlayer requester, ChurchRecord record, Order order, long now) {
        var server = requester.level().getServer();
        var temple = ReligionData.get(server).temple(record.temple());
        var ledger = TransferLedgerData.get(server);
        var rights = RightsStateData.get(server);
        var institution = InstitutionData.get(server).institution(temple.id());
        var treasury = temple.treasury();
        var context = rights.context(order.treasury());
        var owner = SubjectRef.institution(temple.id());
        if (institution == null || !institution.active() || !order.treasury().equals(institution.treasuryContainerId())
                || !order.treasury().equals(treasury.containerId()) || !owner.equals(treasury.owner())
                || context == null || context.accessPolicy() != AccessPolicy.INSTITUTION
                || !owner.equals(context.custodian()) || !owner.equals(context.defaultBeneficialOwner())
                || !(SupplyFlowService.container(server, treasury) instanceof BaseContainerBlockEntity inventory))
            throw new IllegalStateException("原财库登记或实物库存有变化");
        if (order.payment() == null) {
            var payer = SubjectRef.character(order.listener());
            var purse = ContainerIds.playerPersonal(payer.id());
            var bag = rights.ensureContext(purse, "player:" + payer.id() + ":personal", payer, payer, AccessPolicy.PRIVATE);
            if (!bag.defaultBeneficialOwner().equals(payer) || !bag.custodian().equals(payer))
                throw new IllegalStateException("个人库存归属待核对");
            var request = new TransferRequest(UUID.randomUUID(), payer, TransferIntent.PAYMENT,
                    List.of(new TransferLeg(purse, order.treasury(), EMERALD, order.emeralds())),
                    List.of(new ExpectedRevision(purse, bag.revision()), new ExpectedRevision(order.treasury(), context.revision())),
                    "church-reading:" + order.id(), now, Map.of());
            order = order.payment(request);
            put(order);
            var receipt = new TransferService(rights, ledger).submit(request, Map.of(
                    purse, new TransferEndpoint(purse, requester.getInventory(), requester.getInventory().getNonEquipmentItems().size()),
                    order.treasury(), new TransferEndpoint(order.treasury(), inventory)), now);
            if (receipt.successful() && receipt.lawful()) {
                mark(requester.getPersistentData(), request.transferId());
                mark(inventory.getPersistentData(), request.transferId());
                inventory.setChanged();
            }
        }
        var request = order.payment();
        var receipt = matchingReceipt(ledger, request);
        if (!receipt.successful()) {
            put(order.payment(null));
            throw new IllegalStateException("费用未交割，请核对本人背包和财库空间");
        }
        if (!marked(requester.getPersistentData(), request.transferId()) || !marked(inventory.getPersistentData(), request.transferId()))
            throw new IllegalStateException("原背包或财库缺少支付凭据，暂不重复收款");
        for (var expected : request.expectedRevisions()) {
            var current = rights.context(expected.containerId());
            long finalRevision = expected.revision() + 1;
            if (current == null || current.revision() < finalRevision
                    || !Long.valueOf(finalRevision).equals(receipt.finalRevisions().get(expected.containerId())))
                throw new IllegalStateException("原费用对应的物权凭据等待核对");
        }
        return order;
    }

    private static TransferReceipt matchingReceipt(TransferLedgerData ledger, TransferRequest request) {
        var receipt = ledger.receipt(request.transferId());
        if (receipt == null || !receipt.lawful() || !request.identity().equals(ledger.requestIdentity(request.transferId())))
            throw new IllegalStateException("原费用交接等待核对，暂不重复收款");
        return receipt;
    }

    private static void mark(CompoundTag data, UUID receipt) {
        var evidence = data.getCompoundOrEmpty(EVIDENCE);
        evidence.putBoolean(receipt.toString(), true);
        data.put(EVIDENCE, evidence);
    }

    private static boolean marked(CompoundTag data, UUID receipt) {
        return data.getCompoundOrEmpty(EVIDENCE).getBooleanOr(receipt.toString(), false);
    }

    private static UUID person(ServerPlayer requester) {
        UUID id = ReligionService.currentCharacter(requester);
        if (id == null || requester.isSpectator()) throw new IllegalStateException("请以当前在生人物办理代读委托");
        return id;
    }

    private Order owned(ServerPlayer requester, UUID id) {
        var order = orders.get(id);
        if (order == null || !order.listener().equals(person(requester)))
            throw new IllegalStateException("找不到本人的代读委托");
        return order;
    }

    private void put(Order order) {
        orders.put(order.id(), order);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        var rates = new ListTag();
        fees.forEach((id, emeralds) -> {
            var rate = new CompoundTag();
            rate.store("Temple", UUIDUtil.CODEC, id);
            rate.putInt("Emeralds", emeralds);
            rates.add(rate);
        });
        tag.put("Fees", rates);
        var entries = new ListTag();
        orders.values().forEach(order -> entries.add(order.save()));
        tag.put("Orders", entries);
        return tag;
    }

    private static ReadingOrders load(CompoundTag tag, HolderLookup.Provider lookup) {
        var data = new ReadingOrders();
        for (Tag entry : PersistentDataAccess.compounds(tag, "Fees")) {
            var rate = (CompoundTag) entry;
            int fee = rate.getIntOr("Emeralds", 0);
            if (fee < 1 || fee > 64 || data.fees.putIfAbsent(ChurchLifeData.uuid(rate, "Temple"), fee) != null)
                throw new IllegalArgumentException("invalid reading tariff");
        }
        for (Tag entry : ChurchLifeData.list(tag, "Orders", 4096)) {
            var order = Order.load((CompoundTag) entry);
            if (data.orders.putIfAbsent(order.id(), order) != null) throw new IllegalArgumentException("duplicate reading order");
        }
        return data;
    }
}
