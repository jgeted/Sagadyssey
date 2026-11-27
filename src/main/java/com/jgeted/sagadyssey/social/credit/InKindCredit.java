package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/** An obligation to replace consumable goods that were physically delivered. */
public record InKindCredit(UUID id, UUID creditor, UUID debtor, ItemFingerprint item,
                           int principal, int outstanding, long issuedAt, long dueAt,
                           long originalDueAt, boolean extended) {
    public InKindCredit(UUID id, UUID creditor, UUID debtor, ItemFingerprint item,
                        int principal, int outstanding, long issuedAt, long dueAt) {
        this(id, creditor, debtor, item, principal, outstanding, issuedAt, dueAt, dueAt, false);
    }

    public InKindCredit {
        if (id == null || creditor == null || debtor == null || creditor.equals(debtor) || item == null
                || principal <= 0 || outstanding < 0 || outstanding > principal || originalDueAt <= issuedAt
                || (extended ? dueAt <= originalDueAt : dueAt != originalDueAt)) {
            throw new IllegalArgumentException("Invalid in-kind credit");
        }
    }

    InKindCredit paid(int quantity) {
        if (quantity <= 0 || quantity > outstanding) throw new IllegalArgumentException("Invalid in-kind payment");
        return new InKindCredit(id, creditor, debtor, item, principal, outstanding - quantity, issuedAt, dueAt,
                originalDueAt, extended);
    }

    InKindCredit extend(long newDueAt) {
        if (extended || outstanding == 0 || newDueAt <= dueAt) throw new IllegalArgumentException("Invalid extension");
        return new InKindCredit(id, creditor, debtor, item, principal, outstanding, issuedAt, newDueAt,
                originalDueAt, true);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.store("Id", UUIDUtil.CODEC, id);
        tag.store("Creditor", UUIDUtil.CODEC, creditor);
        tag.store("Debtor", UUIDUtil.CODEC, debtor);
        tag.put("Item", item.save());
        tag.putInt("Principal", principal);
        tag.putInt("Outstanding", outstanding);
        tag.putLong("Issued", issuedAt);
        tag.putLong("Due", dueAt);
        tag.putLong("OriginalDue", originalDueAt);
        tag.putBoolean("Extended", extended);
        return tag;
    }

    static InKindCredit load(CompoundTag tag) {
        long due = tag.getLongOr("Due", -1);
        return new InKindCredit(tag.read("Id", UUIDUtil.CODEC).orElseThrow(),
                tag.read("Creditor", UUIDUtil.CODEC).orElseThrow(),
                tag.read("Debtor", UUIDUtil.CODEC).orElseThrow(),
                ItemFingerprint.load(tag.getCompoundOrEmpty("Item")),
                tag.getIntOr("Principal", 0), tag.getIntOr("Outstanding", -1),
                tag.getLongOr("Issued", -1), due, tag.getLongOr("OriginalDue", due), tag.getBooleanOr("Extended", false));
    }
}
