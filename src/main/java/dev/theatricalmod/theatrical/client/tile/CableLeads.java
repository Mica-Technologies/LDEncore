/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.tile;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;

import java.util.ArrayList;
import java.util.List;

/**
 * The short lead a fixture draws from a cable beside it to its own body.
 *
 * A DMX cable's arm ends at the middle of the face it shares with the fixture, which is right for
 * a block that fills its space and wrong for a flat one: beside a ceiling panel or under a wall
 * sconce the arm stopped in mid air, a block's width from the light it feeds. The lead carries it
 * on: straight in when the body is in line with the arm, otherwise in a little way and then across
 * to the nearest point of the body, so it always lands on the fixture rather than passing it.
 *
 * Pure geometry in block-local coordinates (0..1), so it can be reasoned about without a world.
 */
public final class CableLeads {

    /** Half the cable's visible thickness: the cable models are 2 px across (7..9). */
    public static final double HALF = 1D / 16D;
    private static final double EPSILON = 1.0E-4D;

    private CableLeads() {
    }

    /**
     * The boxes of the lead from a cable on {@code side} to {@code body}, or none when the cable's
     * arm already meets the body.
     */
    public static List<AxisAlignedBB> lead(EnumFacing side, AxisAlignedBB body) {
        List<AxisAlignedBB> out = new ArrayList<>();
        int n = axisIndex(side.getAxis());
        boolean positive = side.getAxisDirection() == EnumFacing.AxisDirection.POSITIVE;
        double face = positive ? 1D : 0D;
        double[] min = {body.minX, body.minY, body.minZ};
        double[] max = {body.maxX, body.maxY, body.maxZ};

        // Where the arm arrives: the middle of the shared face.
        double[] start = {0.5D, 0.5D, 0.5D};
        start[n] = face;

        // How deep into the block the body begins and ends, measured from that face.
        double bodyNear = positive ? 1D - max[n] : min[n];
        double bodyFar = positive ? 1D - min[n] : max[n];

        int a = (n + 1) % 3;
        int b = (n + 2) % 3;
        boolean inLine = start[a] >= min[a] - EPSILON && start[a] <= max[a] + EPSILON
                && start[b] >= min[b] - EPSILON && start[b] <= max[b] + EPSILON;

        if (inLine) {
            if (bodyNear <= EPSILON) {
                return out;
            }
            out.add(segment(start, depthPoint(start, n, positive, bodyNear), n));
            return out;
        }

        // Off to one side: go in to a depth inside the body's own span, then across to it.
        double elbowDepth;
        if (bodyFar - bodyNear >= 4 * HALF) {
            elbowDepth = Math.max(bodyNear + HALF, Math.min(2 * HALF, bodyFar - HALF));
        } else {
            elbowDepth = (bodyNear + bodyFar) / 2D;
        }
        double[] elbow = depthPoint(start, n, positive, elbowDepth);
        out.add(segment(start, elbow, n));

        // Across: first along a, then along b, each stopping at the body's surface.
        double[] point = elbow.clone();
        for (int axis : new int[]{a, b}) {
            double target = clamp(point[axis], min[axis], max[axis]);
            if (Math.abs(target - point[axis]) > EPSILON) {
                double[] next = point.clone();
                next[axis] = target;
                out.add(segment(point, next, axis));
                point = next;
            }
        }
        return out;
    }

    private static double[] depthPoint(double[] start, int n, boolean positive, double depth) {
        double[] p = start.clone();
        p[n] = positive ? 1D - depth : depth;
        return p;
    }

    /** A box of the cable's thickness from one point to another along one axis, overlapping at each joint. */
    private static AxisAlignedBB segment(double[] from, double[] to, int axis) {
        double[] lo = new double[3];
        double[] hi = new double[3];
        for (int i = 0; i < 3; i++) {
            if (i == axis) {
                lo[i] = Math.min(from[i], to[i]);
                hi[i] = Math.max(from[i], to[i]);
            } else {
                lo[i] = from[i] - HALF;
                hi[i] = from[i] + HALF;
            }
        }
        // Run on past the far end by the cable's half-thickness, so an elbow has no notch; but
        // never out of the block.
        if (to[axis] >= from[axis]) {
            hi[axis] = Math.min(1D, hi[axis] + HALF);
        } else {
            lo[axis] = Math.max(0D, lo[axis] - HALF);
        }
        return new AxisAlignedBB(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int axisIndex(EnumFacing.Axis axis) {
        switch (axis) {
            case X:
                return 0;
            case Y:
                return 1;
            case Z:
            default:
                return 2;
        }
    }
}
