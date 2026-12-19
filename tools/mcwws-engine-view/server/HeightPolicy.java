import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;

// These members are copied into ServerLevel at class-load time.
final class HeightPolicy {
    private long[] mcwwsAwakeUntil;

    static int mcwwsSectionLimit(int count, ServerLevel world) {
        if (count != 131 || world.getMinY() != -64 || world.dimension() != Level.OVERWORLD) return count;
        var players = world.players();
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).getY() >= 288) return count;
        }
        return 24;
    }

    private static boolean mcwwsEnginePosition(ServerLevel world, double x, double y, double z) {
        return y >= 320 && y <= 1921 && x >= -3500 && x < 3556
                && z >= -2739 && z < 4301 && world.dimension() == Level.OVERWORLD
                && world.getMinY() == -64 && world.getHeight() == 2096;
    }

    private boolean mcwwsAreaAwake(ServerLevel world, double x, double y, double z) {
        // Give the full tile two seconds of grace after its last nearby player.
        if (mcwwsAwakeUntil == null) mcwwsAwakeUntil = new long[111 * 110 * 26];
        int tile = (((int) (x + 3500) / 64) * 110 + (int) (z + 2739) / 64) * 26 + (int) (y - 320) / 64;
        long time = world.getGameTime();
        if (mcwwsAwakeUntil[tile] > time) return true;

        var players = world.players();
        for (int i = 0; i < players.size(); i++) {
            var player = players.get(i);
            double dx = player.getX() - x;
            double dz = player.getZ() - z;
            if (Math.abs(player.getY() - y) <= 96 && dx * dx + dz * dz <= 160 * 160) {
                mcwwsAwakeUntil[tile] = time + 40;
                return true;
            }
        }
        return false;
    }

    private boolean mcwwsPauseEntity(ServerLevel world, Entity entity) {
        if (entity instanceof Player || entity.isVehicle()
                || !mcwwsEnginePosition(world, entity.getX(), entity.getBoundingBox().minY, entity.getZ())) return false;
        return !mcwwsAreaAwake(world, entity.getX(), entity.getY(), entity.getZ());
    }

    public <T> int mcwwsDispatch(BiConsumer<BlockPos, T> consumer, BlockPos pos, T type,
            LevelTicks<T> queue, ScheduledTick<T> tick, ServerLevel world, long time, int budget) {
        if (!mcwwsEnginePosition(world, pos.getX(), pos.getY(), pos.getZ())) {
            consumer.accept(pos, type);
            return budget;
        }
        boolean awake = mcwwsAreaAwake(world, pos.getX(), pos.getY(), pos.getZ());
        if (awake && budget > 0) {
            consumer.accept(pos, type);
            return budget - 1;
        }
        int delay = awake ? 1 : 20 + ((pos.getX() * 31 + pos.getZ()) & 7);
        queue.schedule(new ScheduledTick<>(type, pos, time + delay, tick.priority(), tick.subTickOrder()));
        return budget;
    }
}
