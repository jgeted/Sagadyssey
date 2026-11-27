package com.jgeted.sagadyssey.social.credit;

import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import com.jgeted.sagadyssey.worldsim.transfer.TransferLeg;
import com.jgeted.sagadyssey.worldsim.transfer.TransferRequest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

record InstitutionLoan(UUID id, UUID institution, UUID settlement, UUID officer, UUID borrower,
                       UUID treasury, String dimension, BlockPos position, int principal, int days,
                       CreditPurpose purpose, long offerUntil, @Nullable TransferRequest pending,
                       @Nullable UUID repayment) {
    InstitutionLoan {
        if (officer.equals(borrower) || principal < 1 || principal > 64 || days < 1 || days > 30
                || dimension.isBlank() || offerUntil < 0)
            throw new IllegalArgumentException("invalid institution loan offer");
        if (pending != null) {
            boolean issue = pending.authority().equals(authority(id, true));
            var wallet = ContainerIds.playerPersonal(borrower);
            var source = issue ? treasury : wallet;
            var destination = issue ? wallet : treasury;
            boolean quantity = pending.legs().size() == 1
                    && (issue ? pending.legs().getFirst().quantity() == principal : pending.legs().getFirst().quantity() <= principal);
            if (!quantity || repayment != null
                    || pending.intent() != (issue ? TransferIntent.DELIVERY : TransferIntent.PAYMENT)
                    || !pending.authority().equals(authority(id, issue))
                    || !pending.initiatedBy().equals(SubjectRef.character(borrower))
                    || !pending.legs().getFirst().equals(new TransferLeg(source, destination, EstateCreditSettlement.EMERALD,
                            pending.legs().getFirst().quantity()))
                    || pending.expectedRevisions().size() != 2
                    || !pending.expectedRevisions().stream().map(revision -> revision.containerId()).collect(Collectors.toSet())
                            .equals(Set.of(source, destination))
                    || !pending.sourceAuthorities().equals(issue ? Map.of(treasury, SubjectRef.institution(institution)) : Map.of()))
                throw new IllegalArgumentException("invalid pending institution loan transfer");
        }
    }

    InstitutionLoan pending(@Nullable TransferRequest request) {
        return new InstitutionLoan(id, institution, settlement, officer, borrower, treasury, dimension, position, principal,
                days, purpose, offerUntil, request, repayment);
    }

    InstitutionLoan repaid(UUID operation) {
        return new InstitutionLoan(id, institution, settlement, officer, borrower, treasury, dimension, position, principal,
                days, purpose, offerUntil, null, operation);
    }

    boolean issuing() { return pending != null && pending.authority().equals(authority(id, true)); }

    static String authority(UUID loan, boolean issue) { return "institution-credit:" + loan + (issue ? ":issue" : ":repay"); }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.store("Id", UUIDUtil.CODEC, id);
        tag.store("Institution", UUIDUtil.CODEC, institution);
        tag.store("Settlement", UUIDUtil.CODEC, settlement);
        tag.store("Officer", UUIDUtil.CODEC, officer);
        tag.store("Borrower", UUIDUtil.CODEC, borrower);
        tag.store("Treasury", UUIDUtil.CODEC, treasury);
        tag.putString("Dimension", dimension);
        tag.putLong("Position", position.asLong());
        tag.putInt("Principal", principal);
        tag.putInt("Days", days);
        tag.putString("Purpose", purpose.name());
        tag.putLong("OfferUntil", offerUntil);
        if (pending != null) {
            tag.store("Operation", UUIDUtil.CODEC, pending.transferId());
            tag.put("Pending", pending.identity());
            tag.putLong("RequestedAt", pending.requestedAt());
        }
        if (repayment != null) tag.store("Repayment", UUIDUtil.CODEC, repayment);
        return tag;
    }

    static InstitutionLoan load(CompoundTag tag) {
        if (!tag.contains("Position") || tag.contains("Operation") != tag.contains("Pending"))
            throw new IllegalArgumentException("invalid institution loan record");
        var request = tag.contains("Pending") ? TransferRequest.fromIdentity(id(tag, "Operation"),
                tag.getCompoundOrEmpty("Pending"), tag.getLongOr("RequestedAt", 0)) : null;
        return new InstitutionLoan(id(tag, "Id"), id(tag, "Institution"), id(tag, "Settlement"), id(tag, "Officer"),
                id(tag, "Borrower"), id(tag, "Treasury"), tag.getStringOr("Dimension", ""),
                BlockPos.of(tag.getLongOr("Position", 0)), tag.getIntOr("Principal", 0), tag.getIntOr("Days", 0),
                CreditPurpose.valueOf(tag.getStringOr("Purpose", "")), tag.getLongOr("OfferUntil", -1), request,
                tag.read("Repayment", UUIDUtil.CODEC).orElse(null));
    }

    private static UUID id(CompoundTag tag, String name) { return tag.read(name, UUIDUtil.CODEC).orElseThrow(); }
}
