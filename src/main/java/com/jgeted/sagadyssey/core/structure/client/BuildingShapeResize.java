package com.jgeted.sagadyssey.core.structure.client;

import com.jgeted.sagadyssey.core.structure.BuildingTool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;

/** A drag keeps the opposing box face or the center of a round shape in place. */
record BuildingShapeResize(BuildingWandClient.Geometry initial, BlockPos anchor, int angle,
                           BuildingBookProjection.ResizeGrip grip, int worldHeight) {
    record Draft(int a, int b, int c, BlockPos anchor, BuildingBookProjection.Resize drawing) {}

    Draft at(double dx, double dy) {
        int steps = grip.steps(dx, dy);
        int a = initial.a(), b = initial.b(), c = initial.c();
        var shape = initial.shape();
        var side = grip.side();
        boolean vertical = side.getAxis() == Direction.Axis.Y;
        boolean turned = angle == 90 || angle == 270;
        var offset = BlockPos.ZERO;
        if (shape.usesSelection()) {
            if (vertical) b = grow(b, steps, Math.min(BuildingTool.MAX_SPAN, worldHeight));
            else if ((side.getAxis() == Direction.Axis.X) != turned) a = grow(a, steps, BuildingTool.MAX_SPAN);
            else c = grow(c, steps, BuildingTool.MAX_SPAN);
            if (side.getAxisDirection() == Direction.AxisDirection.NEGATIVE) {
                int difference = vertical ? b - initial.b() : (a - initial.a()) + (c - initial.c());
                offset = offset.relative(side, difference);
            }
        } else if (vertical && shape.cylinder()) {
            b = grow(b, steps, Math.min(BuildingTool.MAX_SPAN, worldHeight));
            if (side == Direction.DOWN) offset = offset.below(b - initial.b());
        } else {
            a = grow(a, steps, shape.maxRadius(worldHeight));
            int shift = initial.a() - a;
            offset = new BlockPos(shift, shape.cylinder() || shape.hemisphere() ? 0 : shift, shift);
        }
        var size = worldSize(shape, a, b, c, turned);
        return new Draft(a, b, c, anchor.offset(offset), new BuildingBookProjection.Resize(size, offset));
    }

    private static int grow(int start, int change, int maximum) {
        return (int) Math.clamp((long) start + change, 1, maximum);
    }

    private static Vec3i worldSize(BuildingTool.Shape shape, int a, int b, int c, boolean turned) {
        if (shape.usesSelection()) return turned ? new Vec3i(c, b, a) : new Vec3i(a, b, c);
        int diameter = 2 * a + 1;
        int height = shape.cylinder() ? b : shape.hemisphere() ? a + 1 : diameter;
        return new Vec3i(diameter, height, diameter);
    }
}
