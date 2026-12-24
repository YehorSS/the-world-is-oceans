package fleet;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.*;
import net.minecraft.world.phys.Vec3;

/** Client-side sailing ambience: ocean wake, wind in sails, mast/yard creaking, and wooden deck footsteps. */
final class ShipAudio {
    private static int wakeCd;
    private static int windCd;
    private static int creakCd;
    private static int propCd;
    private static float lastYardAngle;
    private static float lastBoomAngle;
    private static Vec3 lastDeckLocal = Vec3.ZERO;
    private static double stepDist;
    private static int lastShipId = -1;

    static void tick(Minecraft mc) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || mc.isPaused()) return;

        Ship ship = player.getVehicle() instanceof Ship v ? v : Course.aboard(player);
        if (ship == null || ship.parts.isEmpty()) {
            lastShipId = -1;
            stepDist = 0;
            return;
        }
        if (ship.getId() != lastShipId) {
            lastShipId = ship.getId();
            lastYardAngle = ship.visualAngle;
            lastBoomAngle = ship.visualBoom;
            lastDeckLocal = ship.frame().local(player.position());
            stepDist = 0;
        }

        var rnd = level.getRandom();
        double speed = ship.getDeltaMovement().horizontalDistance();
        var wind = ship.wind();

        // 1. Sea & hull water wash (scales with ship speed)
        if (wakeCd > 0) wakeCd--;
        if (speed > 0.025 && wakeCd <= 0) {
            float vol = (float) Math.clamp(0.14 + speed * 0.95, 0.14, 0.62);
            float pitch = (float) Math.clamp(0.75 + speed * 0.65 + (rnd.nextFloat() - 0.5f) * 0.12f, 0.68f, 1.25f);
            level.playLocalSound(player.getX(), player.getY() - 0.5, player.getZ(),
                SoundEvents.BOAT_PADDLE_WATER, SoundSource.AMBIENT, vol, pitch, false);
            wakeCd = (int) Math.clamp(20 - speed * 26, 7, 20);
        }

        // 2. Wind & canvas rustle (stronger with unfurled sails and high winds)
        if (windCd > 0) windCd--;
        if (windCd <= 0 && (ship.drop() > 0 || wind.speed() > 5.0)) {
            float windFactor = (float) Math.clamp(wind.speed() / 18.0, 0.15, 1.0);
            float sailFactor = ship.drop() > 0 ? (0.45f + 0.14f * ship.drop()) : 0.25f;
            float vol = Math.clamp(0.12f + windFactor * sailFactor * 0.35f, 0.10f, 0.55f);
            float pitch = 0.55f + windFactor * 0.35f + (rnd.nextFloat() - 0.5f) * 0.08f;
            level.playLocalSound(player.getX(), player.getY() + 2.5, player.getZ(),
                SoundEvents.WOOL_STEP, SoundSource.AMBIENT, vol, pitch, false);
            if (wind.hurricane() || wind.speed() > 11.0) {
                level.playLocalSound(player.getX(), player.getY() + 3.0, player.getZ(),
                    SoundEvents.WEATHER_RAIN, SoundSource.WEATHER, 0.18f * windFactor, 0.72f, false);
            }
            windCd = (int) Math.clamp(34 - wind.speed() * 1.4, 12, 34);
        }

        // 3. Mast / yardarm / boom rotation & wave heel creaking
        if (creakCd > 0) creakCd--;
        float dYard = Math.abs(ship.visualAngle - lastYardAngle);
        float dBoom = Math.abs(ship.visualBoom - lastBoomAngle);
        lastYardAngle = ship.visualAngle;
        lastBoomAngle = ship.visualBoom;
        boolean turningRig = dYard > 0.35f || dBoom > 0.45f;
        boolean heavyRoll = Math.abs(ship.roll()) > 0.07f && speed > 0.04;
        if (creakCd <= 0 && (turningRig || heavyRoll)) {
            float vol = turningRig ? 0.34f : 0.20f;
            float pitch = 0.42f + rnd.nextFloat() * 0.14f;
            level.playLocalSound(player.getX(), player.getY() + 2.0, player.getZ(),
                SoundEvents.WOODEN_DOOR_OPEN, SoundSource.BLOCKS, vol, pitch, false);
            creakCd = turningRig ? 14 : 36;
        }

        // 4. Underwater propeller churn sound at high RPM
        if (propCd > 0) propCd--;
        float rpm = Math.abs(ship.steamRpm());
        if (rpm > 6.0f && propCd <= 0) {
            float pVol = Math.clamp(0.12f + rpm * 0.008f, 0.12f, 0.36f);
            float pPitch = Math.clamp(0.55f + rpm * 0.018f, 0.55f, 1.35f);
            level.playLocalSound(player.getX(), player.getY() - 1.2, player.getZ(),
                SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.AMBIENT, pVol, pPitch, false);
            propCd = (int) Math.clamp(22 - rpm * 0.35f, 8, 22);
        }

        // 5. Wooden deck footsteps when walking on the ship
        Vec3 nowLocal = ship.frame().local(player.position());
        if (!player.isPassenger() && player.onGround() && !player.isInWater()) {
            double moved = Math.hypot(nowLocal.x - lastDeckLocal.x, nowLocal.z - lastDeckLocal.z);
            if (moved > 0.01 && moved < 1.5) {
                stepDist += moved;
                if (stepDist >= 1.65) {
                    stepDist = 0;
                    float pitch = 0.90f + rnd.nextFloat() * 0.18f;
                    level.playLocalSound(player.getX(), player.getY(), player.getZ(),
                        SoundEvents.WOOD_STEP, SoundSource.PLAYERS, 0.40f, pitch, false);
                }
            }
        }
        lastDeckLocal = nowLocal;
    }
}
