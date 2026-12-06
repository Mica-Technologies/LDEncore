/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;

/**
 * Rusty, a cowboy mule doll. His head turns to watch the nearest player. Entirely client-side:
 * nothing is saved or synced, and the server's copy does nothing at all.
 */
public class TileEntityDoll extends TileEntity implements ITickable {

    /** How far away Rusty notices someone, in blocks. */
    private static final double WATCH_RANGE = 10D;
    /** Most degrees the head turns in a tick. */
    private static final float TURN_SPEED = 4F;
    /** How far the head turns from facing straight ahead, either way. */
    private static final float MAX_TURN = 75F;

    /** Head yaw relative to the body's front, degrees; client only. */
    public float headYaw;
    public float prevHeadYaw;

    @Override
    public void update() {
        if (!world.isRemote) {
            return;
        }
        prevHeadYaw = headYaw;
        EntityPlayer player = world.getClosestPlayer(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, WATCH_RANGE, false);
        float target = 0F;
        if (player != null) {
            double dx = player.posX - (pos.getX() + 0.5D);
            double dz = player.posZ - (pos.getZ() + 0.5D);
            // World yaw of the direction to the player, clockwise from south, as the blockstate turns.
            float toPlayer = (float) Math.toDegrees(Math.atan2(-dx, dz));
            target = wrap(toPlayer - bodyYaw());
            target = Math.max(-MAX_TURN, Math.min(MAX_TURN, target));
        }
        float delta = wrap(target - headYaw);
        headYaw += Math.max(-TURN_SPEED, Math.min(TURN_SPEED, delta));
    }

    /** The body's yaw, clockwise from south, from the blockstate's facing. */
    private float bodyYaw() {
        net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
        if (state.getPropertyKeys().contains(dev.theatricalmod.theatrical.block.radio.BlockRadioProp.FACING)) {
            return dev.theatricalmod.theatrical.block.radio.BlockRadioProp.yRotation(state.getValue(dev.theatricalmod.theatrical.block.radio.BlockRadioProp.FACING));
        }
        return 0F;
    }

    private static float wrap(float degrees) {
        float d = degrees % 360F;
        if (d >= 180F) {
            d -= 360F;
        }
        if (d < -180F) {
            d += 360F;
        }
        return d;
    }
}
