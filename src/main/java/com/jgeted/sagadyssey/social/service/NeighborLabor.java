package com.jgeted.sagadyssey.social.service;

import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import java.util.Objects;
import java.util.UUID;

/** One agreed harvest in each direction, with the crop and the destination fixed when offered. */
public record NeighborLabor(UUID meeting, String dimension, Leg first, Leg second,
                            long startsAt, long expiresAt, Stage stage) {
    public enum Stage { OFFERED, ACCEPTED, ACTIVE, COMPLETED, EXPIRED;
        public boolean closed() { return this == COMPLETED || this == EXPIRED; }
    }

    public record Leg(UUID worker, UUID beneficiary, UUID household, BlockPos crop, BlockPos basket,
                      String expectedCrop, boolean done) {
        public Leg {
            Objects.requireNonNull(worker);
            Objects.requireNonNull(beneficiary);
            Objects.requireNonNull(household);
            crop = crop.immutable();
            basket = basket.immutable();
            if (worker.equals(beneficiary) || crop.distSqr(basket) > 9
                    || expectedCrop == null || expectedCrop.isBlank() || expectedCrop.length() > 1024)
                throw new IllegalArgumentException("invalid neighbor harvest leg");
        }

        Leg fulfilled() { return new Leg(worker, beneficiary, household, crop, basket, expectedCrop, true); }

        CompoundTag save() {
            var tag = new CompoundTag();
            tag.store("Worker", UUIDUtil.CODEC, worker);
            tag.store("Beneficiary", UUIDUtil.CODEC, beneficiary);
            tag.store("Household", UUIDUtil.CODEC, household);
            tag.putLong("Crop", crop.asLong());
            tag.putLong("Basket", basket.asLong());
            tag.putString("ExpectedCrop", expectedCrop);
            tag.putBoolean("Done", done);
            return tag;
        }

        static Leg load(CompoundTag tag) {
            return new Leg(id(tag, "Worker"), id(tag, "Beneficiary"), id(tag, "Household"),
                    BlockPos.of(tag.getLongOr("Crop", 0)), BlockPos.of(tag.getLongOr("Basket", 0)),
                    tag.getStringOr("ExpectedCrop", ""), tag.getBooleanOr("Done", false));
        }
    }

    public NeighborLabor {
        Objects.requireNonNull(meeting);
        Objects.requireNonNull(stage);
        if (dimension == null || dimension.isBlank() || startsAt < 0 || expiresAt <= startsAt
                || !first.worker().equals(second.beneficiary()) || !second.worker().equals(first.beneficiary())
                || first.household().equals(second.household()) || first.crop().equals(second.crop())
                || (stage == Stage.COMPLETED) != (first.done() && second.done())
                || (stage == Stage.OFFERED || stage == Stage.ACCEPTED) && (first.done() || second.done()))
            throw new IllegalArgumentException("invalid neighbor labor agreement");
    }

    public Leg forWorker(UUID worker) {
        if (first.worker().equals(worker)) return first;
        return second.worker().equals(worker) ? second : null;
    }

    NeighborLabor accept() {
        if (stage != Stage.OFFERED) throw new IllegalStateException("labor already answered");
        return new NeighborLabor(meeting, dimension, first, second, startsAt, expiresAt, Stage.ACCEPTED);
    }

    NeighborLabor begin(long now) {
        if (stage != Stage.ACCEPTED || now >= expiresAt) throw new IllegalStateException("labor offer expired");
        return new NeighborLabor(meeting, dimension, first, second, now + 200, now + 24_000, Stage.ACTIVE);
    }

    NeighborLabor finish(UUID worker) {
        var leg = forWorker(worker);
        if (stage != Stage.ACTIVE || leg == null || leg.done()) throw new IllegalStateException("invalid labor fulfillment");
        var left = leg == first ? first.fulfilled() : first;
        var right = leg == second ? second.fulfilled() : second;
        return new NeighborLabor(meeting, dimension, left, right, startsAt, expiresAt,
                left.done() && right.done() ? Stage.COMPLETED : Stage.ACTIVE);
    }

    NeighborLabor expire() {
        return new NeighborLabor(meeting, dimension, first, second, startsAt, expiresAt, Stage.EXPIRED);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Meeting", UUIDUtil.CODEC, meeting);
        tag.putString("Dimension", dimension);
        tag.put("First", first.save());
        tag.put("Second", second.save());
        tag.putLong("Starts", startsAt);
        tag.putLong("Expires", expiresAt);
        tag.putString("Stage", stage.name());
        return tag;
    }

    static NeighborLabor load(CompoundTag tag) {
        return new NeighborLabor(id(tag, "Meeting"), tag.getStringOr("Dimension", ""),
                Leg.load(tag.getCompoundOrEmpty("First")), Leg.load(tag.getCompoundOrEmpty("Second")),
                tag.getLongOr("Starts", -1), tag.getLongOr("Expires", -1), Stage.valueOf(tag.getStringOr("Stage", "")));
    }

    private static UUID id(CompoundTag tag, String key) {
        return tag.read(key, UUIDUtil.CODEC).orElseThrow();
    }
}
