package com.jgeted.sagadyssey.social.household;

import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/** A meeting's negotiated terms. The credit ledger remains the authority on any debt. */
public record NeighborFoodProposal(UUID meeting, UUID borrower, UUID provider, Mode mode,
                                   int requested, @Nullable ItemFingerprint item, int offered,
                                   long dueAt, int revision, Stage stage) {
    public enum Mode { GIFT, LOAN }
    public enum Stage { REQUESTED, OFFERED, ACCEPTED, REFUSED, BLOCKED, FULFILLED }

    public NeighborFoodProposal {
        Objects.requireNonNull(meeting);
        Objects.requireNonNull(borrower);
        Objects.requireNonNull(provider);
        Objects.requireNonNull(mode);
        Objects.requireNonNull(stage);
        if (borrower.equals(provider) || requested <= 0 || offered < 0 || offered > requested || revision < 0
                || (offered > 0) != (item != null)
                || (stage == Stage.OFFERED || stage == Stage.ACCEPTED || stage == Stage.FULFILLED) && item == null
                || mode == Mode.LOAN && dueAt <= 0 || mode == Mode.GIFT && dueAt != 0) {
            throw new IllegalArgumentException("Invalid food proposal");
        }
    }

    public NeighborFoodProposal offer(ItemFingerprint offeredItem, int quantity) {
        if (stage != Stage.REQUESTED) throw new IllegalStateException("No pending food request");
        return new NeighborFoodProposal(meeting, borrower, provider, mode, requested, offeredItem, quantity,
                dueAt, revision + 1, Stage.OFFERED);
    }

    public NeighborFoodProposal advance(Stage next) {
        boolean valid = switch (stage) {
            case REQUESTED -> next == Stage.REFUSED || next == Stage.BLOCKED;
            case OFFERED -> next == Stage.ACCEPTED || next == Stage.REFUSED || next == Stage.BLOCKED;
            case ACCEPTED -> next == Stage.FULFILLED || next == Stage.BLOCKED;
            default -> false;
        };
        if (!valid) throw new IllegalStateException("Invalid proposal transition");
        return new NeighborFoodProposal(meeting, borrower, provider, mode, requested, item, offered,
                dueAt, revision + 1, next);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Meeting", UUIDUtil.CODEC, meeting);
        tag.store("Borrower", UUIDUtil.CODEC, borrower);
        tag.store("Provider", UUIDUtil.CODEC, provider);
        tag.putString("Mode", mode.name());
        tag.putInt("Requested", requested);
        if (item != null) tag.put("Item", item.save());
        tag.putInt("Offered", offered);
        tag.putLong("Due", dueAt);
        tag.putInt("Revision", revision);
        tag.putString("Stage", stage.name());
        return tag;
    }

    public static NeighborFoodProposal load(CompoundTag tag) {
        return new NeighborFoodProposal(tag.read("Meeting", UUIDUtil.CODEC).orElseThrow(),
                tag.read("Borrower", UUIDUtil.CODEC).orElseThrow(), tag.read("Provider", UUIDUtil.CODEC).orElseThrow(),
                Mode.valueOf(tag.getStringOr("Mode", "")), tag.getIntOr("Requested", 0),
                tag.getCompound("Item").map(ItemFingerprint::load).orElse(null), tag.getIntOr("Offered", 0),
                tag.getLongOr("Due", 0), tag.getIntOr("Revision", -1), Stage.valueOf(tag.getStringOr("Stage", "")));
    }
}
