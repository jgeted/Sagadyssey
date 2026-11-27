package com.jgeted.sagadyssey.social.religion.life;

import com.jgeted.sagadyssey.social.institution.InstitutionData;
import com.jgeted.sagadyssey.social.institution.InstitutionTreasury;
import com.jgeted.sagadyssey.worldsim.rights.ContainerContext;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;

import java.util.UUID;

import static com.jgeted.sagadyssey.social.religion.life.TestamentData.id;

record InstitutionEstatePayment(ContainerContext context, BaseContainerBlockEntity inventory, String dimension) {
    private static final String ACKNOWLEDGEMENTS = "SagadysseyEstatePayments";

    static InstitutionEstatePayment treasury(MinecraftServer server, SubjectRef creditor, String dimension, BlockPos position) {
        var institution = InstitutionData.get(server).institution(creditor.id());
        var treasury = InstitutionTreasury.at(server, institution, dimension, position);
        return new InstitutionEstatePayment(treasury.context(), treasury.inventory(), dimension);
    }

    void recordLocation(CompoundTag payment, UUID representative) {
        payment.store("Treasury", UUIDUtil.CODEC, context.containerId());
        payment.putString("Dimension", dimension);
        payment.putLong("Position", inventory.getBlockPos().asLong());
        payment.store("Representative", UUIDUtil.CODEC, representative);
    }

    void acknowledge(UUID payment) {
        var persistent = inventory.getPersistentData();
        var acknowledgements = persistent.getCompoundOrEmpty(ACKNOWLEDGEMENTS);
        acknowledgements.putBoolean(payment.toString(), true);
        persistent.put(ACKNOWLEDGEMENTS, acknowledgements);
        inventory.setChanged();
    }

    static void requireAcknowledgement(MinecraftServer server, SubjectRef creditor, CompoundTag payment,
                                       UUID operation) {
        var endpoint = treasury(server, creditor, payment.getStringOr("Dimension", ""),
                BlockPos.of(payment.getLongOr("Position", 0)));
        if (!id(payment, "Treasury").equals(endpoint.context().containerId())
                || !endpoint.inventory().getPersistentData().getCompoundOrEmpty(ACKNOWLEDGEMENTS)
                .getBooleanOr(operation.toString(), false))
            throw new IllegalStateException("原财库缺少匹配的实物入库凭据，账目等待核对");
    }
}
