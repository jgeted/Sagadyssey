package com.jgeted.sagadyssey.worldsim.transfer;

import com.jgeted.sagadyssey.core.MinecraftApi;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record TransferRequest(UUID transferId, SubjectRef initiatedBy, TransferIntent intent,
                              List<TransferLeg> legs, List<ExpectedRevision> expectedRevisions,
                              String authority, long requestedAt,
                              Map<UUID, SubjectRef> sourceAuthorities) {
    public TransferRequest(UUID transferId, SubjectRef initiatedBy, TransferIntent intent,
                           List<TransferLeg> legs, List<ExpectedRevision> expectedRevisions,
                           String authority, long requestedAt) {
        this(transferId, initiatedBy, intent, legs, expectedRevisions, authority, requestedAt,
                Map.of());
    }

    /**
     * Durable intent used for replay checks. Retry timestamps are observational;
     * leg order, revisions, actors and authority are part of the request identity.
     */
    public net.minecraft.nbt.CompoundTag identity() {
        var tag = new net.minecraft.nbt.CompoundTag();
        tag.putInt("Version", 1);
        tag.put("Actor", initiatedBy.save());
        tag.putString("Intent", intent.name());
        tag.putString("Authority", authority);
        var legTags = new net.minecraft.nbt.ListTag();
        for (var leg : legs) {
            var entry = new net.minecraft.nbt.CompoundTag();
            entry.store("Source", UUIDUtil.CODEC, leg.sourceContainerId());
            entry.store("Destination", UUIDUtil.CODEC, leg.destinationContainerId());
            entry.put("Item", leg.fingerprint().save());
            entry.putInt("Quantity", leg.quantity());
            // Omitted constraints retain the exact legacy identity and replay evidence.
            if (leg.sourceSlot() >= 0) entry.putInt("SourceSlot", leg.sourceSlot());
            if (leg.destinationSlot() >= 0) entry.putInt("DestinationSlot", leg.destinationSlot());
            legTags.add(entry);
        }
        tag.put("Legs", legTags);
        var revisionTags = new net.minecraft.nbt.ListTag();
        expectedRevisions.stream().sorted(java.util.Comparator
                .comparing((ExpectedRevision revision) -> revision.containerId().toString())
                .thenComparingLong(ExpectedRevision::revision)).forEach(revision -> {
                    var entry = new net.minecraft.nbt.CompoundTag();
                    entry.store("Container", UUIDUtil.CODEC, revision.containerId());
                    entry.putLong("Revision", revision.revision());
                    revisionTags.add(entry);
                });
        tag.put("ExpectedRevisions", revisionTags);
        var authorityTags = new net.minecraft.nbt.ListTag();
        sourceAuthorities.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).forEach(authorityEntry -> {
                    var entry = new net.minecraft.nbt.CompoundTag();
                    entry.store("Container", UUIDUtil.CODEC, authorityEntry.getKey());
                    entry.put("Actor", authorityEntry.getValue().save());
                    authorityTags.add(entry);
                });
        tag.put("SourceAuthorities", authorityTags);
        return tag;
    }

    /** Rebuilds only the recorded intent for receipt verification, never a new transfer. */
    public static TransferRequest fromIdentity(UUID operation, CompoundTag identity, long recordedAt) {
        if (identity.getIntOr("Version", 0) != 1) throw new IllegalArgumentException("Unknown transfer intent");
        var legs = new ArrayList<TransferLeg>();
        for (Tag value : MinecraftApi.listOfType(identity, "Legs", Tag.TAG_COMPOUND)) {
            CompoundTag leg = (CompoundTag) value;
            legs.add(new TransferLeg(leg.read("Source", UUIDUtil.CODEC).orElseThrow(),
                    leg.read("Destination", UUIDUtil.CODEC).orElseThrow(),
                    ItemFingerprint.load(leg.getCompoundOrEmpty("Item")), leg.getIntOr("Quantity", 0)));
        }
        var revisions = new ArrayList<ExpectedRevision>();
        for (Tag value : MinecraftApi.listOfType(identity, "ExpectedRevisions", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            revisions.add(new ExpectedRevision(entry.read("Container", UUIDUtil.CODEC).orElseThrow(),
                    entry.getLongOr("Revision", -1)));
        }
        var authorities = new HashMap<UUID, SubjectRef>();
        for (Tag value : MinecraftApi.listOfType(identity, "SourceAuthorities", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) value;
            if (authorities.put(entry.read("Container", UUIDUtil.CODEC).orElseThrow(),
                    SubjectRef.load(entry.getCompoundOrEmpty("Actor"))) != null) {
                throw new IllegalArgumentException("Duplicate transfer authority");
            }
        }
        TransferRequest request = new TransferRequest(operation, SubjectRef.load(identity.getCompoundOrEmpty("Actor")),
                TransferIntent.valueOf(identity.getStringOr("Intent", "")), legs, revisions,
                identity.getStringOr("Authority", ""), recordedAt, authorities);
        if (!request.identity().equals(identity)) throw new IllegalArgumentException("Transfer evidence mismatch");
        return request;
    }

    public TransferRequest {
        if (transferId == null || initiatedBy == null || intent == null || legs == null || legs.isEmpty()) {
            throw new IllegalArgumentException("incomplete transfer request");
        }
        legs = List.copyOf(legs);
        expectedRevisions = List.copyOf(expectedRevisions == null ? List.of() : expectedRevisions);
        authority = authority == null ? "" : authority;
        sourceAuthorities = Map.copyOf(sourceAuthorities == null ? Map.of() : sourceAuthorities);
    }
}
