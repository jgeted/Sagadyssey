package com.jgeted.sagadyssey.social.governance;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

public record LevyDeferral(UUID assessment, long originalDue, long proposedDue,
                           long requestedAt, UUID decidedBy, long decidedAt, Status status) {
    public enum Status { REQUESTED, APPROVED, DECLINED }

    public LevyDeferral {
        Objects.requireNonNull(assessment);
        Objects.requireNonNull(status);
        if (originalDue < 0 || proposedDue <= Math.max(originalDue, requestedAt) || requestedAt < 0
                || status == Status.REQUESTED && (decidedBy != null || decidedAt != -1)
                || status != Status.REQUESTED && (decidedBy == null || decidedAt < requestedAt))
            throw new IllegalArgumentException("invalid levy deferral");
    }

    LevyDeferral decide(UUID actor, boolean approve, long now) {
        if (status != Status.REQUESTED) throw new IllegalStateException("申请已有决定");
        return new LevyDeferral(assessment, originalDue, proposedDue, requestedAt, actor, now,
                approve ? Status.APPROVED : Status.DECLINED);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Assessment", UUIDUtil.CODEC, assessment);
        tag.putLong("OriginalDue", originalDue);
        tag.putLong("ProposedDue", proposedDue);
        tag.putLong("Requested", requestedAt);
        if (decidedBy != null) tag.store("DecidedBy", UUIDUtil.CODEC, decidedBy);
        tag.putLong("DecidedAt", decidedAt);
        tag.putString("Status", status.name());
        return tag;
    }

    static LevyDeferral load(CompoundTag tag) {
        return new LevyDeferral(tag.read("Assessment", UUIDUtil.CODEC).orElseThrow(), tag.getLongOr("OriginalDue", -1),
                tag.getLongOr("ProposedDue", -1), tag.getLongOr("Requested", -1),
                tag.read("DecidedBy", UUIDUtil.CODEC).orElse(null), tag.getLongOr("DecidedAt", -2),
                Status.valueOf(tag.getStringOr("Status", "")));
    }
}
