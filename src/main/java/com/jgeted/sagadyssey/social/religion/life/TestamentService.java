package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.core.MinecraftApi;
import com.jgeted.sagadyssey.social.character.CharacterRegistryData;
import com.jgeted.sagadyssey.social.credit.CreditLedgerData;
import com.jgeted.sagadyssey.social.credit.EstateCreditSettlement;
import com.jgeted.sagadyssey.social.credit.EstateCreditSettlement.Kind;
import com.jgeted.sagadyssey.social.household.HouseholdBereavement;
import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.OfficeAuthority;
import com.jgeted.sagadyssey.social.language.SocialLanguageData;
import com.jgeted.sagadyssey.social.religion.ReligionData;
import com.jgeted.sagadyssey.social.religion.ReligionService;
import com.jgeted.sagadyssey.social.religion.TempleRecord;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ContainerContext;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

/** An attested bequest of one deposited stack. The chapel is custodian until a lawful delivery. */
final class TestamentService {
    private TestamentService() {}

    static UUID deposit(TempleRecord temple, LivingEntity author, LivingEntity clerk, LivingEntity executor,
                        LivingEntity beneficiary, ItemStack offered, int quantity) {
        var server = server(author);
        long now = server.overworld().getGameTime();
        UUID authorId = person(author), clerkId = person(clerk), executorId = person(executor), beneficiaryId = person(beneficiary);
        if (Set.of(authorId, clerkId, executorId, beneficiaryId).size() != 4)
            throw new IllegalArgumentException("遗嘱人、见证人、执行人和受益人须是不同人物");
        requireClerk(server, temple, clerk, now);
        meet(server, temple, author, clerk);
        meet(server, temple, author, executor);
        meet(server, temple, author, beneficiary);
        if (offered.isEmpty() || quantity < 1 || quantity > offered.getCount() || quantity > offered.getMaxStackSize())
            throw new IllegalArgumentException("须出示一组实际持有的物品，并填写组内数量");

        var data = TestamentData.get(server);
        if (data.hasOpenDeed(authorId)) throw new IllegalStateException("请先办理或撤回原有遗嘱");
        UUID deedId = UUID.randomUUID();
        var rights = RightsStateData.get(server);
        var owner = SubjectRef.character(authorId);
        var bag = bag(rights, author, authorId);
        var inventory = ReligionService.inventory(author);
        var item = ItemFingerprint.of(offered);
        checkDeposit(rights, bag, inventory, offered, item, quantity, now);
        var deed = new CompoundTag();
        deed.store("Id", UUIDUtil.CODEC, deedId);
        deed.store("Temple", UUIDUtil.CODEC, temple.id());
        deed.store("Author", UUIDUtil.CODEC, authorId);
        deed.store("Witness", UUIDUtil.CODEC, clerkId);
        deed.store("Executor", UUIDUtil.CODEC, executorId);
        deed.store("Beneficiary", UUIDUtil.CODEC, beneficiaryId);
        deed.putLong("AttestedAt", now);
        deed.putString("State", "DRAFT");
        deed.put("Item", item.save());
        deed.putInt("Quantity", quantity);
        deed.put("DeclaredStack", MinecraftApi.saveItem(offered.copyWithCount(quantity), server.registryAccess()));
        var custodian = SubjectRef.institution(temple.id());
        UUID vaultId = vault(deedId);
        var vaultContext = rights.ensureContext(vaultId, "testament:" + deedId, custodian, custodian, AccessPolicy.INSTITUTION);
        data.add(deedId, deed);
        var request = request(deed, authorId, TransferIntent.ISSUE, bag, vaultContext, Map.of(), now);
        submit(server, data, deed, request, inventory, data.custody(deed, server.registryAccess()), "DEPOSIT", now);
        return deedId;
    }

    static void verify(UUID deedId, LivingEntity executor, LivingEntity clerk) {
        var server = server(executor);
        long now = server.overworld().getGameTime();
        var data = TestamentData.get(server);
        var deed = data.deed(deedId);
        requireExecutor(server, deed, executor, clerk);
        UUID actor = person(executor), verifier = person(clerk);
        reconcile(server, data, deed);
        String state = deed.getStringOr("State", "");
        if (Set.of("VERIFIED", "DELIVERED", "EXHAUSTED").contains(state)) return;
        var death = CharacterRegistryData.get(server).byId(id(deed, "Author"));
        var report = HouseholdBereavement.report(server, actor, id(deed, "Author"), now);
        if (!state.equals("DEPOSITED") || death == null || death.alive()
                || death.deathGameTime() <= deed.getLongOr("AttestedAt", -1) || report == null)
            throw new IllegalStateException("需要生前已交存的遗嘱和执行人实际获知的死亡凭据");
        requireCustody(server, data, deed, now);
        deed.store("Verifier", UUIDUtil.CODEC, verifier);
        deed.store("DeathReport", UUIDUtil.CODEC, report.id());
        deed.putLong("VerifiedAt", now);
        deed.putString("State", "VERIFIED");
        data.setDirty();
    }

    static UUID deliver(UUID deedId, LivingEntity executor, LivingEntity beneficiary, LivingEntity clerk) {
        var server = server(executor);
        var deed = TestamentData.get(server).deed(deedId);
        if (!person(executor).equals(id(deed, "Executor")) || !person(beneficiary).equals(id(deed, "Beneficiary")))
            throw new IllegalStateException("须由原执行人和指定受益人领取");
        requireExecutor(server, deed, executor, clerk);
        return release(server, deed, executor, beneficiary, clerk, "DELIVERY");
    }

    static UUID withdraw(UUID deedId, LivingEntity author, LivingEntity clerk) {
        var server = server(author);
        var deed = TestamentData.get(server).deed(deedId);
        if (!person(author).equals(id(deed, "Author"))) throw new IllegalStateException("只能撤回本人原遗嘱");
        return release(server, deed, author, author, clerk, "WITHDRAWAL");
    }

    static List<String> debts(UUID deedId, LivingEntity executor, LivingEntity clerk) {
        var server = server(executor);
        var data = TestamentData.get(server);
        var deed = data.deed(deedId);
        requireExecutor(server, deed, executor, clerk);
        reconcile(server, data, deed);
        if (!Set.of("VERIFIED", "EXHAUSTED", "DELIVERED").contains(deed.getStringOr("State", "")))
            throw new IllegalStateException("请先在原教区核验遗嘱");
        UUID author = id(deed, "Author");
        var credits = CreditLedgerData.get(server);
        var lines = new ArrayList<String>();
        credits.agreements().stream().filter(debt -> debt.debtor().equals(SubjectRef.character(author))
                && !debt.status().terminal()).sorted(java.util.Comparator.comparing(com.jgeted.sagadyssey.social.credit.CreditAgreement::id))
                .forEach(debt -> lines.add(debtLine(server, "emerald", debt.id(), debt.creditor(),
                        EstateCreditSettlement.EMERALD, debt.outstandingEmeralds(), deed)));
        credits.outstandingGoods(author).forEach(debt -> lines.add(debtLine(server, "goods", debt.id(), SubjectRef.character(debt.creditor()),
                debt.item(), debt.outstanding(), deed)));
        return List.copyOf(lines);
    }

    private static String debtLine(MinecraftServer server, String kind, UUID debt, SubjectRef creditor, ItemFingerprint item,
                                   int outstanding, CompoundTag deed) {
        var record = creditor.type() == SubjectRef.SubjectType.CHARACTER ? CharacterRegistryData.get(server).byId(creditor.id()) : null;
        var institutions = InstitutionData.get(server);
        var institution = creditor.type() == SubjectRef.SubjectType.INSTITUTION ? institutions.institution(creditor.id()) : null;
        String recipient = institution != null ? institution.name() : record != null ? record.name() : creditor.id().toString();
        String match = "待另行核对";
        if (item.equals(item(deed)) && remaining(deed) > 0) {
            if (record != null && record.alive()) match = "可用同类原物清偿";
            var parish = institutions.institution(id(deed, "Temple"));
            if (localInstitution(parish, institution)) match = "可由财库执事用 repay-institution 办理";
        }
        return kind + " " + debt + " · " + recipient + " · 尚欠 " + outstanding + " " + item.itemId() + " · " + match;
    }

    static UUID repay(UUID deedId, Kind kind, UUID agreement, LivingEntity executor, LivingEntity creditor, LivingEntity clerk) {
        return repay(deedId, kind, agreement, executor, creditor, clerk, null);
    }

    static UUID repayInstitution(UUID deedId, UUID agreement, LivingEntity executor, LivingEntity representative,
                                 LivingEntity clerk, BlockPos position) {
        return repay(deedId, Kind.EMERALD, agreement, executor, representative, clerk, position);
    }

    private static UUID repay(UUID deedId, Kind kind, UUID agreement, LivingEntity executor, LivingEntity recipient,
                              LivingEntity clerk, BlockPos treasuryPosition) {
        var server = server(executor);
        long now = server.overworld().getGameTime();
        var data = TestamentData.get(server);
        var deed = data.deed(deedId);
        var temple = requireExecutorIdentity(server, deed, executor, clerk);
        var credits = CreditLedgerData.get(server);
        if (kind == Kind.EMERALD && credits.hasPendingInstitutionTransfer(agreement))
            throw new IllegalStateException("原财库还有待核对的交接凭据，暂缓遗产还款");
        var debt = EstateCreditSettlement.debt(credits, kind, agreement, id(deed, "Author"));
        var creditor = debt.creditor();
        UUID receiver = person(recipient);
        InstitutionEstatePayment treasury = null;
        if (treasuryPosition == null) {
            if (!SubjectRef.character(receiver).equals(creditor) || person(clerk).equals(receiver))
                throw new IllegalStateException("须由原债权人与独立的教区人员实际到场");
            meet(server, temple, executor, clerk);
            if (recipient != executor) meet(server, temple, executor, recipient);
            meet(server, temple, clerk, recipient);
        } else {
            var institutions = InstitutionData.get(server);
            if (creditor.type() != SubjectRef.SubjectType.INSTITUTION
                    || !localInstitution(institutions.institution(temple.id()), institutions.institution(creditor.id()))
                    || !institutions.authority(SubjectRef.character(receiver), creditor.id(), OfficeAuthority.MANAGE_TREASURY, now).allowed()
                    || receiver.equals(person(executor)) || receiver.equals(person(clerk)))
                throw new IllegalStateException("须由原债权机构有权管理财库的独立人员到场");
            String dimension = temple.alms().dimension();
            if (!dimension.equals(executor.level().dimension().identifier().toString()))
                throw new IllegalStateException("须在原教区所在维度办理");
            meetAt(server, executor, clerk, treasuryPosition);
            meetAt(server, executor, recipient, treasuryPosition);
            meetAt(server, clerk, recipient, treasuryPosition);
            treasury = InstitutionEstatePayment.treasury(server, creditor, dimension, treasuryPosition);
        }
        reconcile(server, data, deed);
        for (var value : payments(deed)) {
            var row = (CompoundTag) value;
            if (kind.name().equals(row.getStringOr("Kind", "")) && agreement.equals(id(row, "Agreement"))) {
                if (!payee(row).equals(creditor)) throw new IllegalStateException("原回执的债权人发生变化");
                return id(row, "Receipt");
            }
        }
        int quantity = Math.min(debt.outstanding(), remaining(deed));
        if (!deed.getStringOr("State", "").equals("VERIFIED") || quantity <= 0 || !debt.item().equals(item(deed)))
            throw new IllegalStateException("请先核验遗嘱，交存原物中须还有与未结债务相符的物品");
        var contents = requireCustody(server, data, deed, now);
        var rights = RightsStateData.get(server);
        UUID source = vault(deedId);
        var destination = treasury == null ? bag(rights, recipient, receiver) : treasury.context();
        var request = request(deed, person(executor), TransferIntent.PAYMENT, rights.context(source), destination,
                Map.of(source, SubjectRef.character(id(deed, "Author"))), now, quantity,
                EstateCreditSettlement.authority(deedId, kind, agreement));
        var payment = new CompoundTag();
        payment.putString("Kind", kind.name());
        payment.store("Agreement", UUIDUtil.CODEC, agreement);
        payment.store("Creditor", UUIDUtil.CODEC, creditor.id());
        if (treasury != null) {
            payment.putString("CreditorType", creditor.type().name());
            treasury.recordLocation(payment, receiver);
        }
        deed.put("PendingDebt", payment);
        submit(server, data, deed, request, contents,
                treasury == null ? ReligionService.inventory(recipient) : treasury.inventory(), "DEBT", now, treasury);
        return request.transferId();
    }

    private static boolean localInstitution(com.jgeted.sagadyssey.social.institution.InstitutionRecord parish,
                                            com.jgeted.sagadyssey.social.institution.InstitutionRecord creditor) {
        return parish != null && parish.active() && creditor != null && creditor.active() && creditor.settlementId() != null
                && creditor.settlementId().equals(parish.settlementId());
    }

    private static TempleRecord requireExecutor(MinecraftServer server, CompoundTag deed, LivingEntity executor, LivingEntity clerk) {
        var temple = requireExecutorIdentity(server, deed, executor, clerk);
        meet(server, temple, executor, clerk);
        return temple;
    }

    private static TempleRecord requireExecutorIdentity(MinecraftServer server, CompoundTag deed, LivingEntity executor, LivingEntity clerk) {
        UUID actor = person(executor), verifier = person(clerk);
        if (!id(deed, "Executor").equals(actor) || verifier.equals(id(deed, "Author"))
                || verifier.equals(id(deed, "Beneficiary")) || verifier.equals(actor))
            throw new IllegalStateException("须由原执行人与有权的教区核验人当面办理");
        var temple = temple(server, deed);
        requireClerk(server, temple, clerk, server.overworld().getGameTime());
        return temple;
    }

    private static UUID release(MinecraftServer server, CompoundTag deed, LivingEntity actor, LivingEntity recipient,
                                LivingEntity clerk, String operation) {
        long now = server.overworld().getGameTime();
        var temple = temple(server, deed);
        requireClerk(server, temple, clerk, now);
        meet(server, temple, actor, clerk);
        if (actor != recipient) meet(server, temple, actor, recipient);
        var data = TestamentData.get(server);
        reconcile(server, data, deed);
        boolean withdrawal = operation.equals("WITHDRAWAL");
        String state = deed.getStringOr("State", "");
        if (state.equals(withdrawal ? "CLOSED" : "DELIVERED") && deed.contains("Settlement"))
            return id(deed, "Settlement");
        if (!state.equals(withdrawal ? "DEPOSITED" : "VERIFIED"))
            throw new IllegalStateException("遗嘱当前状态无法办理此项交付");
        if (!withdrawal) requireUnencumberedEstate(server, deed);
        var contents = requireCustody(server, data, deed, now);
        var rights = RightsStateData.get(server);
        UUID source = vault(id(deed, "Id"));
        var destination = bag(rights, recipient, person(recipient));
        var authorities = withdrawal ? Map.<UUID, SubjectRef>of()
                : Map.of(source, SubjectRef.character(id(deed, "Author")));
        var request = request(deed, person(actor), withdrawal ? TransferIntent.RETURN : TransferIntent.GIFT,
                rights.context(source), destination, authorities, now);
        submit(server, data, deed, request, contents, ReligionService.inventory(recipient), operation, now);
        return request.transferId();
    }

    private static void checkDeposit(RightsStateData rights, ContainerContext bag, Container inventory,
                                     ItemStack offered, ItemFingerprint item, int quantity, long now) {
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!item.matches(stack)) continue;
            var claims = rights.claimsAt(bag.containerId(), slot, item);
            if (!ItemStack.isSameItemSameComponents(stack, offered) || claims.size() > 1
                    || claims.stream().anyMatch(claim -> !claim.beneficialOwner().equals(bag.defaultBeneficialOwner())
                            || claim.quantity() != stack.getCount() || !claim.encumbrances().isEmpty()
                            || !claim.reservations().isEmpty()))
                throw new IllegalStateException("同批物品存在异主、抵押、预留或记录不符");
            count += stack.getCount();
        }
        if (count - rights.reservedQuantity(bag.containerId(), item, null, now) < quantity)
            throw new IllegalStateException("本人可交存的实际物品数量不足");
    }

    private static Container requireCustody(MinecraftServer server, TestamentData data, CompoundTag deed, long now) {
        var vault = data.custody(deed, server.registryAccess());
        var stack = vault.getItem(0);
        var item = item(deed);
        UUID vaultId = vault(id(deed, "Id"));
        var rights = RightsStateData.get(server);
        var context = rights.context(vaultId);
        var claims = rights.claimsAt(vaultId, 0, item);
        var custodian = SubjectRef.institution(id(deed, "Temple"));
        if (!exactStack(server.registryAccess(), deed, stack, remaining(deed)) || context == null
                || !context.custodian().equals(custodian) || !context.defaultBeneficialOwner().equals(custodian)
                || claims.size() != 1 || rights.reservedQuantity(vaultId, item, null, now) != 0)
            throw new IllegalStateException("教区交存的实物、权属或预留状态待核对");
        var claim = claims.getFirst();
        if (!claim.beneficialOwner().equals(SubjectRef.character(id(deed, "Author"))) || !claim.custodian().equals(custodian)
                || claim.quantity() != stack.getCount() || !claim.encumbrances().equals(Set.of("issued"))
                || !claim.reservations().isEmpty() || !claim.provenance().equals(authority(deed)))
            throw new IllegalStateException("教区交存批次的原产权或保管凭据已变化");
        return vault;
    }

    private static void requireUnencumberedEstate(MinecraftServer server, CompoundTag deed) {
        requireNoOutstandingDebt(server, id(deed, "Author"));
    }

    static void requireNoOutstandingDebt(MinecraftServer server, UUID author) {
        var credit = CreditLedgerData.get(server);
        if (credit.hasPendingInstitutionCredit(author))
            throw new IllegalStateException("机构信用的实物交接仍待核对");
        if (!credit.outstandingGoods(author).isEmpty() || credit.agreements().stream()
                .anyMatch(agreement -> agreement.debtor().equals(SubjectRef.character(author)) && !agreement.status().terminal()))
            throw new IllegalStateException("原人物尚有未结债务，遗赠暂缓核对");
    }

    static ContainerContext bag(RightsStateData rights, LivingEntity body, UUID person) {
        var principal = SubjectRef.character(person);
        var context = rights.ensureContext(ReligionService.personalContainer(body), "character:personal",
                principal, principal, AccessPolicy.PRIVATE);
        if (!context.defaultBeneficialOwner().equals(principal) || !context.custodian().equals(principal))
            throw new IllegalStateException("实际背包的权属不符");
        return context;
    }

    private static TransferRequest request(CompoundTag deed, UUID actor, TransferIntent intent, ContainerContext from,
                                           ContainerContext to, Map<UUID, SubjectRef> authorities, long now) {
        return request(deed, actor, intent, from, to, authorities, now, remaining(deed), authority(deed));
    }

    private static TransferRequest request(CompoundTag deed, UUID actor, TransferIntent intent, ContainerContext from,
                                           ContainerContext to, Map<UUID, SubjectRef> authorities, long now, int quantity, String authority) {
        return new TransferRequest(UUID.randomUUID(), SubjectRef.character(actor), intent,
                List.of(new TransferLeg(from.containerId(), to.containerId(), item(deed), quantity)),
                List.of(new ExpectedRevision(from.containerId(), from.revision()), new ExpectedRevision(to.containerId(), to.revision())),
                authority, now, authorities);
    }

    private static void submit(MinecraftServer server, TestamentData data, CompoundTag deed, TransferRequest request,
                               Container from, Container to, String operation, long now) {
        submit(server, data, deed, request, from, to, operation, now, null);
    }

    private static void submit(MinecraftServer server, TestamentData data, CompoundTag deed, TransferRequest request,
                               Container from, Container to, String operation, long now, InstitutionEstatePayment treasury) {
        var leg = request.legs().getFirst();
        data.begin(deed, request, operation);
        var receipt = new TransferService(RightsStateData.get(server), TransferLedgerData.get(server)).submit(request, Map.of(
                leg.sourceContainerId(), new TransferEndpoint(leg.sourceContainerId(), from),
                leg.destinationContainerId(), new TransferEndpoint(leg.destinationContainerId(), to)), now);
        if (treasury != null && receipt.successful()) treasury.acknowledge(request.transferId());
        reconcile(server, data, deed);
        if (!receipt.successful()) throw new IllegalStateException(receipt.reason());
    }

    private static void reconcile(MinecraftServer server, TestamentData data, CompoundTag deed) {
        if (!deed.contains("PendingId")) return;
        UUID pending = id(deed, "PendingId");
        var ledger = TransferLedgerData.get(server);
        var receipt = ledger.receipt(pending);
        if (receipt == null || !receipt.lawful() || !deed.getCompoundOrEmpty("Pending").equals(ledger.requestIdentity(pending)))
            throw new IllegalStateException("上次实物交接待核对，须找回原回执");
        String operation = deed.getStringOr("Operation", "");
        var request = pendingRequest(deed, receipt.completedAt());
        int quantity = switch (operation) {
            case "DEPOSIT" -> receipt.successful() ? remaining(deed) : 0;
            case "DEBT" -> remaining(deed) - (receipt.successful() ? request.legs().getFirst().quantity() : 0);
            default -> receipt.successful() ? 0 : remaining(deed);
        };
        var stack = data.custody(deed, server.registryAccess()).getItem(0);
        if (!exactStack(server.registryAccess(), deed, stack, quantity))
            throw new IllegalStateException("实物与交接回执不一致，遗嘱暂停核对");
        if (receipt.successful()) {
            var rights = RightsStateData.get(server);
            for (var expected : request.expectedRevisions()) {
                var context = rights.context(expected.containerId());
                if (!Long.valueOf(expected.revision() + 1).equals(receipt.finalRevisions().get(expected.containerId()))
                        || context == null || context.revision() < expected.revision() + 1)
                    throw new IllegalStateException("物权修订与原回执不一致，遗嘱暂停核对");
            }
            if (operation.equals("DEBT")) {
                var payment = deed.getCompoundOrEmpty("PendingDebt").copy();
                var creditor = payee(payment);
                UUID treasury = creditor.type() == SubjectRef.SubjectType.INSTITUTION ? id(payment, "Treasury") : null;
                if (treasury != null) InstitutionEstatePayment.requireAcknowledgement(server, creditor, payment, pending);
                EstateCreditSettlement.confirm(CreditLedgerData.get(server), rights, ledger, request, id(deed, "Id"),
                        Kind.valueOf(payment.getStringOr("Kind", "")), id(payment, "Agreement"),
                        id(deed, "Author"), id(deed, "Executor"), creditor, treasury);
                payment.store("Receipt", UUIDUtil.CODEC, pending);
                payment.putInt("Quantity", request.legs().getFirst().quantity());
                var history = payments(deed).copy();
                history.add(payment);
                deed.put("DebtPayments", history);
                if (quantity == 0) deed.putString("State", "EXHAUSTED");
            } else {
                deed.putString("State", switch (operation) {
                    case "DEPOSIT" -> "DEPOSITED";
                    case "DELIVERY" -> "DELIVERED";
                    case "WITHDRAWAL" -> "CLOSED";
                    default -> throw new IllegalStateException("unknown testament operation");
                });
                deed.store(operation.equals("DEPOSIT") ? "Deposit" : "Settlement", UUIDUtil.CODEC, pending);
            }
        } else if (operation.equals("DEPOSIT")) {
            deed.putString("State", "CLOSED");
        }
        data.clearPending(deed);
    }

    static String status(MinecraftServer server, UUID deedId, LivingEntity viewer) {
        var data = TestamentData.get(server);
        var deed = data.deed(deedId);
        UUID viewerId = person(viewer);
        if (!List.of(id(deed, "Author"), id(deed, "Witness"), id(deed, "Executor"), id(deed, "Beneficiary")).contains(viewerId))
            throw new IllegalArgumentException("找不到可由本人办理的遗嘱");
        reconcile(server, data, deed);
        return switch (deed.getStringOr("State", "")) {
            case "DEPOSITED" -> "原物已交存，等待办理";
            case "VERIFIED" -> "遗嘱已核验，等待当面交付";
            case "DELIVERED" -> "遗赠已交付。回执 " + id(deed, "Settlement");
            case "EXHAUSTED" -> "交存原物已全部用于还债，遗赠没有剩余物品";
            case "CLOSED" -> "遗嘱已撤回或未交存成功";
            default -> "遗嘱登记待核对";
        };
    }

    static List<UUID> knownDeeds(MinecraftServer server, LivingEntity viewer) {
        UUID person = person(viewer);
        return TestamentData.get(server).knownDeeds(person);
    }

    static void validate(CompoundTag deed, HolderLookup.Provider registries) {
        if (!Set.of("DRAFT", "DEPOSITED", "VERIFIED", "DELIVERED", "CLOSED", "EXHAUSTED").contains(deed.getStringOr("State", ""))
                || deed.getIntOr("Quantity", 0) < 1 || deed.getIntOr("Quantity", 0) > 99
                || deed.getLongOr("AttestedAt", -1) < 0) throw new IllegalArgumentException("invalid testament record");
        id(deed, "Temple");
        Set.of(id(deed, "Author"), id(deed, "Executor"), id(deed, "Beneficiary"), id(deed, "Witness"));
        var original = MinecraftApi.parseItemOptional(registries, deed.getCompoundOrEmpty("DeclaredStack"));
        if (!item(deed).matches(original) || original.getCount() != deed.getIntOr("Quantity", -1))
            throw new IllegalArgumentException("invalid testament original stack");
        var agreements = new HashSet<String>();
        var receipts = new HashSet<UUID>();
        for (var value : payments(deed)) {
            var row = (CompoundTag) value;
            var kind = Kind.valueOf(row.getStringOr("Kind", ""));
            validatePayee(row, kind);
            if (!agreements.add(kind + ":" + id(row, "Agreement")) || !receipts.add(id(row, "Receipt"))
                    || row.getIntOr("Quantity", 0) < 1 || row.getIntOr("Quantity", 0) > 99
                    || payee(row).equals(SubjectRef.character(id(deed, "Author"))))
                throw new IllegalArgumentException("invalid testament payment");
        }
        if (payments(deed).size() > 99 || remaining(deed) < 0)
            throw new IllegalArgumentException("invalid testament balance");
        if (deed.contains("PendingId")) pendingRequest(deed, deed.getLongOr("AttestedAt", 0));
        String state = deed.getStringOr("State", "");
        if (Set.of("VERIFIED", "DELIVERED", "EXHAUSTED").contains(state)) {
            id(deed, "Verifier");
            id(deed, "DeathReport");
            if (deed.getLongOr("VerifiedAt", -1) <= deed.getLongOr("AttestedAt", 0))
                throw new IllegalArgumentException("invalid testament verification");
        }
        if (state.equals("EXHAUSTED") != (remaining(deed) == 0) || !payments(deed).isEmpty()
                && !Set.of("VERIFIED", "DELIVERED", "EXHAUSTED").contains(state))
            throw new IllegalArgumentException("testament payment does not match state");
        if (state.equals("DELIVERED")) id(deed, "Settlement");
        if (Set.of("DEPOSITED", "VERIFIED", "DELIVERED", "EXHAUSTED").contains(state)) id(deed, "Deposit");
        var stack = MinecraftApi.parseItemOptional(registries, deed.getCompoundOrEmpty("Custody"));
        if (!deed.contains("PendingId") && (Set.of("DEPOSITED", "VERIFIED").contains(state)
                ? !exactStack(registries, deed, stack, remaining(deed))
                : !stack.isEmpty())) throw new IllegalArgumentException("testament custody mismatch");
    }

    private static boolean exactStack(HolderLookup.Provider registries, CompoundTag deed, ItemStack stack, int quantity) {
        if (quantity == 0) return stack.isEmpty();
        var original = MinecraftApi.parseItemOptional(registries, deed.getCompoundOrEmpty("DeclaredStack"));
        return !original.isEmpty() && stack.getCount() == quantity && ItemStack.isSameItemSameComponents(original, stack);
    }

    private static ListTag payments(CompoundTag deed) {
        return deed.contains("DebtPayments")
                ? com.jgeted.sagadyssey.worldsim.PersistentDataAccess.compounds(deed, "DebtPayments") : new ListTag();
    }

    private static int remaining(CompoundTag deed) {
        int quantity = deed.getIntOr("Quantity", 0);
        for (var value : payments(deed)) quantity -= ((CompoundTag) value).getIntOr("Quantity", 0);
        return quantity;
    }

    private static TransferRequest pendingRequest(CompoundTag deed, long time) {
        var request = TransferRequest.fromIdentity(id(deed, "PendingId"), deed.getCompoundOrEmpty("Pending"), time);
        UUID vault = vault(id(deed, "Id"));
        UUID author = id(deed, "Author");
        UUID executor = id(deed, "Executor");
        UUID beneficiary = id(deed, "Beneficiary");
        if (request.legs().size() != 1 || request.expectedRevisions().size() != 2)
            throw new IllegalArgumentException("invalid testament transfer identity");
        var leg = request.legs().getFirst();
        boolean valid = switch (deed.getStringOr("Operation", "")) {
            case "DEPOSIT" -> request.intent() == TransferIntent.ISSUE && request.initiatedBy().equals(SubjectRef.character(author))
                    && personal(leg.sourceContainerId(), author) && leg.destinationContainerId().equals(vault)
                    && request.sourceAuthorities().isEmpty();
            case "WITHDRAWAL" -> request.intent() == TransferIntent.RETURN && request.initiatedBy().equals(SubjectRef.character(author))
                    && leg.sourceContainerId().equals(vault) && personal(leg.destinationContainerId(), author)
                    && request.sourceAuthorities().isEmpty();
            case "DELIVERY" -> request.intent() == TransferIntent.GIFT && request.initiatedBy().equals(SubjectRef.character(executor))
                    && leg.sourceContainerId().equals(vault) && personal(leg.destinationContainerId(), beneficiary)
                    && request.sourceAuthorities().equals(Map.of(vault, SubjectRef.character(author)));
            case "DEBT" -> debtRequestMatches(deed, request, vault, author, executor);
            default -> false;
        };
        boolean debt = deed.getStringOr("Operation", "").equals("DEBT");
        if (!valid || !leg.fingerprint().equals(item(deed)) || (debt ? leg.quantity() > remaining(deed)
                : leg.quantity() != remaining(deed) || !request.authority().equals(authority(deed))))
            throw new IllegalArgumentException("testament transfer does not match deed");
        return request;
    }

    private static boolean debtRequestMatches(CompoundTag deed, TransferRequest request, UUID vault, UUID author, UUID executor) {
        var payment = deed.getCompoundOrEmpty("PendingDebt");
        var kind = Kind.valueOf(payment.getStringOr("Kind", ""));
        validatePayee(payment, kind);
        var creditor = payee(payment);
        UUID agreement = id(payment, "Agreement");
        var leg = request.legs().getFirst();
        return deed.getStringOr("State", "").equals("VERIFIED") && request.intent() == TransferIntent.PAYMENT
                && request.authority().equals(EstateCreditSettlement.authority(id(deed, "Id"), kind, agreement))
                && request.initiatedBy().equals(SubjectRef.character(executor))
                && leg.sourceContainerId().equals(vault) && (creditor.type() == SubjectRef.SubjectType.INSTITUTION
                ? leg.destinationContainerId().equals(id(payment, "Treasury")) : personal(leg.destinationContainerId(), creditor.id()))
                && request.sourceAuthorities().equals(Map.of(vault, SubjectRef.character(author)));
    }

    private static SubjectRef payee(CompoundTag payment) {
        return new SubjectRef(SubjectRef.SubjectType.valueOf(payment.getStringOr("CreditorType", "CHARACTER")), id(payment, "Creditor"));
    }

    private static void validatePayee(CompoundTag payment, Kind kind) {
        var creditor = payee(payment);
        if (creditor.type() == SubjectRef.SubjectType.CHARACTER && !payment.contains("Treasury")) return;
        if (creditor.type() != SubjectRef.SubjectType.INSTITUTION || kind != Kind.EMERALD
                || !payment.contains("Position") || payment.getStringOr("Dimension", "").isBlank())
            throw new IllegalArgumentException("invalid estate repayment creditor");
        id(payment, "Treasury");
        id(payment, "Representative");
    }

    private static boolean personal(UUID container, UUID person) {
        return container.equals(ContainerIds.playerPersonal(person)) || container.equals(ContainerIds.npcPersonal(person));
    }

    private static ItemFingerprint item(CompoundTag deed) {
        return ItemFingerprint.load(deed.getCompoundOrEmpty("Item"));
    }

    private static UUID vault(UUID deed) { return ContainerIds.named("testament-custody:" + deed); }
    private static String authority(CompoundTag deed) { return "testament:" + id(deed, "Id"); }
    private static TempleRecord temple(MinecraftServer server, CompoundTag deed) { return ReligionData.get(server).temple(id(deed, "Temple")); }

    private static MinecraftServer server(LivingEntity actor) {
        if (!(actor.level() instanceof ServerLevel level) || !level.getServer().isSameThread())
            throw new IllegalStateException("遗嘱须在服务器上办理");
        return level.getServer();
    }

    static UUID person(LivingEntity actor) {
        UUID id = ReligionService.currentCharacter(actor);
        if (id == null || actor.isSleeping() || actor.isSpectator()
                || actor instanceof com.jgeted.sagadyssey.npc.entity.NpcBase npc && npc.getTarget() != null)
            throw new IllegalStateException("需要清醒且可以交谈的原人物");
        return id;
    }

    static void requireClerk(MinecraftServer server, TempleRecord temple, LivingEntity clerk, long now) {
        var principal = SubjectRef.character(person(clerk));
        var institutions = com.jgeted.sagadyssey.social.institution.InstitutionData.get(server);
        // A pre-testament save may already have a chapel officiant with the original, narrow chapel powers.
        boolean originalOfficiant = institutions.authority(principal, temple.id(), OfficeAuthority.CERTIFY_VITAL_RECORD, now).allowed()
                && institutions.authority(principal, temple.id(), OfficeAuthority.PERFORM_PUBLIC_RITE, now).allowed();
        if (!originalOfficiant && !institutions.authority(principal, temple.id(), OfficeAuthority.CERTIFY_TESTAMENT, now).allowed())
            throw new IllegalStateException("这位教区人员没有核验遗嘱的职权");
    }

    static void meet(MinecraftServer server, TempleRecord temple, LivingEntity first, LivingEntity second) {
        if (!ChurchLifeService.present(first, temple, temple.counter()) || !ChurchLifeService.present(second, temple, temple.counter()))
            throw new IllegalStateException("请双方到教区柜台当面办理");
        meetAt(server, first, second, temple.counter());
    }

    private static void meetAt(MinecraftServer server, LivingEntity first, LivingEntity second, BlockPos position) {
        if (first == second || first.level() != second.level() || first.distanceToSqr(second) > 16
                || !first.hasLineOfSight(second) || !second.hasLineOfSight(first)
                || !ReligionService.interacting(first, position) || !ReligionService.interacting(second, position)
                || !SocialLanguageData.get(server).canConverse(person(first), person(second)))
            throw new IllegalStateException("请各方在办理地点当面交谈，并使用彼此听得懂的语言");
    }
}
