import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

// Copied into ServerLevel so the Paperclip classloader does not need the agent at runtime.
final class HeightPolicy {
    static int mcwwsSectionLimit(int count, ServerLevel world) {
        if (count != 131 || world.getMinY() != -64 || world.dimension() != Level.OVERWORLD) return count;
        var players = world.players();
        for (int i = 0; i < players.size(); i++) {
            if (players.get(i).getY() >= 288) return count;
        }
        return 24;
    }
}
