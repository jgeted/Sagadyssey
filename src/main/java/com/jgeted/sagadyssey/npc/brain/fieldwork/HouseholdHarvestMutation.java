package com.jgeted.sagadyssey.npc.brain.fieldwork;

import com.jgeted.sagadyssey.npc.entity.NpcBase;
import com.jgeted.sagadyssey.worldsim.rights.AccessPolicy;
import com.jgeted.sagadyssey.worldsim.rights.AssetClaim;
import com.jgeted.sagadyssey.worldsim.rights.ItemFingerprint;
import com.jgeted.sagadyssey.worldsim.rights.RightsStateData;
import com.jgeted.sagadyssey.worldsim.rights.SubjectRef;
import com.jgeted.sagadyssey.worldsim.transfer.ContainerIds;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** A hired hand reaps into the beneficiary's actual field basket within reach of the crop. */
public final class HouseholdHarvestMutation implements FieldworkCommitService.Mutation {
    private static final int UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private final ServerLevel level;
    private final FieldworkAction action;
    private final BlockState before;
    private final Container basket;
    private final UUID container;
    private final SubjectRef household;
    private final RightsStateData rights;
    private final RightsStateData.TransactionSnapshot snapshot;
    private final Map<Integer, ItemStack> slots = new LinkedHashMap<>();
    private final FieldworkActionReceipt receipt;
    private final Optional<FieldworkCommitService.Blocker> blocker;

    public HouseholdHarvestMutation(ServerLevel level, NpcBase worker, FieldworkAction action,
                                     Container basket, UUID container, SubjectRef household, long now) {
        this.level = level;
        this.action = action;
        this.basket = basket;
        this.container = container;
        this.household = household;
        this.before = level.getBlockState(action.target());
        rights = RightsStateData.get(level.getServer());
        snapshot = rights.snapshotFor(Set.of(container));
        var changes = new ArrayList<FieldworkActionReceipt.ItemDelta>();
        var context = rights.context(container);
        if (!(before.getBlock() instanceof CropBlock crop) || !crop.isMaxAge(before)
                || !NbtUtils.writeBlockState(before).toString().equals(action.expectedState())
                || context == null || !context.defaultBeneficialOwner().equals(household)
                || context.accessPolicy() != AccessPolicy.HOUSEHOLD) {
            blocker = blocked("CROP_OR_RIGHTS_CHANGED", "原作物或本户收获容器已变化");
        } else {
            var claims = snapshot.claims().values().stream().map(AssetClaim::slot).collect(Collectors.toSet());
            var drops = Block.getDrops(before, level, action.target(), null, worker, ItemStack.EMPTY)
                    .stream().filter(stack -> !stack.isEmpty()).toList();
            for (ItemStack stack : drops) {
                for (int slot = 0; slot < basket.getContainerSize(); slot++) {
                    if (!basket.getItem(slot).isEmpty() || !basket.canPlaceItem(slot, stack)
                            || claims.contains(slot) || slots.containsKey(slot)
                            || stack.getCount() > Math.min(stack.getMaxStackSize(), basket.getMaxStackSize())) continue;
                    slots.put(slot, stack.copy());
                    changes.add(new FieldworkActionReceipt.ItemDelta(FieldworkWorldMutation.fingerprint(stack), stack.getCount()));
                    break;
                }
            }
            blocker = slots.isEmpty() || slots.size() != drops.size()
                    ? blocked("FIELD_BASKET_FULL", "本户收获容器无法完整接收产出") : Optional.empty();
        }
        receipt = new FieldworkActionReceipt(action, now, NbtUtils.writeBlockState(Blocks.AIR.defaultBlockState()).toString(),
                changes, 0);
    }

    @Override public Optional<FieldworkCommitService.Blocker> validate() { return blocker; }
    @Override public FieldworkActionReceipt preview() { return receipt; }
    @Override public boolean applySingleBlock() {
        return level.setBlock(action.target(), Blocks.AIR.defaultBlockState(), UPDATE);
    }

    @Override public void applyInventoryAndRights() {
        long revision = rights.bumpContext(container);
        for (var entry : slots.entrySet()) {
            int slot = entry.getKey();
            ItemStack stack = entry.getValue();
            basket.setItem(slot, stack.copy());
            rights.putClaim(new AssetClaim(ContainerIds.named("neighbor-harvest:" + action.key() + ":" + slot),
                    container, slot, ItemFingerprint.of(stack), stack.getCount(), household, household,
                    Set.of(), Set.of(), "neighbor-harvest:" + action.key(), revision));
        }
        basket.setChanged();
    }

    @Override public void rollback() {
        for (int slot : slots.keySet()) basket.setItem(slot, ItemStack.EMPTY);
        basket.setChanged();
        rights.restore(snapshot);
        if (!level.getBlockState(action.target()).equals(before) && !level.setBlock(action.target(), before, UPDATE))
            throw new IllegalStateException("neighbor harvest block rollback failed");
    }

    public void notifyCommitted() { level.updateNeighborsAt(action.target(), Blocks.AIR); }

    private static Optional<FieldworkCommitService.Blocker> blocked(String code, String text) {
        return Optional.of(new FieldworkCommitService.Blocker(code, text));
    }
}
