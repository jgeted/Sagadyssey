package com.jgeted.sagadyssey.social.institution;

import com.jgeted.sagadyssey.npc.brain.fieldwork.FieldworkStorage;
import com.jgeted.sagadyssey.social.needs.SupplyFlowService;
import com.jgeted.sagadyssey.social.production.ProductionContainerIds;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.ContainerContext;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.TransferIntent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;

public record InstitutionTreasury(ContainerContext context, BaseContainerBlockEntity inventory) {
    public static InstitutionTreasury at(MinecraftServer server, InstitutionRecord institution, String dimension, BlockPos position) {
        var level = SupplyFlowService.level(server, dimension);
        if (institution == null || level == null || !level.hasChunkAt(position)
                || !institution.treasuryContainerId().equals(ProductionContainerIds.resolve(server, dimension, position)))
            throw new IllegalStateException("须到该机构登记的原财库");
        var context = RightsStateData.get(server).context(institution.treasuryContainerId());
        var owner = SubjectRef.institution(institution.id());
        if (context == null || context.accessPolicy() != AccessPolicy.INSTITUTION
                || !owner.equals(context.custodian()) || !owner.equals(context.defaultBeneficialOwner()))
            throw new IllegalStateException("财库权属与机构登记不符");
        var point = new FieldworkStorage(dimension, position, context.containerId(), owner,
                AccessPolicy.INSTITUTION, TransferIntent.PAYMENT, "institution treasury");
        var inventory = SupplyFlowService.container(server, point);
        if (inventory instanceof BarrelBlockEntity barrel) return new InstitutionTreasury(context, barrel);
        if (inventory instanceof ChestBlockEntity chest && chest.getBlockState().getValue(ChestBlock.TYPE) == ChestType.SINGLE)
            return new InstitutionTreasury(context, chest);
        throw new IllegalStateException("原财库须有可用的登记木桶或单箱");
    }
}
