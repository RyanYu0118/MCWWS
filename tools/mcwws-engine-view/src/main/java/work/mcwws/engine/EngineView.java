package work.mcwws.engine;

import java.io.*;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

public final class EngineView implements ClientModInitializer {
    private enum Mode { FULL, HIDDEN, MODEL }
    private static volatile Mode active = Mode.FULL;
    private Mode requested = Mode.FULL;
    private Level lastLevel;
    private int[] mesh;

    public static boolean hideHighSections() {
        return active != Mode.FULL;
    }

    public void onInitializeClient() {
        var hide = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.mcwws.height", 297, KeyMapping.Category.MISC));
        var model = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.mcwws.model", 75, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (lastLevel != mc.level) {
                lastLevel = mc.level;
                requested = Mode.FULL;
                apply(Mode.FULL);
            }
            boolean enabled = mc.level != null && mc.player != null && mc.level.dimension() == Level.OVERWORLD
                    && mc.level.getMinY() == -64 && mc.level.getHeight() == 2096;
            boolean changed = false;
            while (hide.consumeClick()) {
                requested = requested == Mode.HIDDEN ? Mode.FULL : Mode.HIDDEN;
                changed = true;
            }
            while (model.consumeClick()) {
                requested = requested == Mode.MODEL ? Mode.FULL : Mode.MODEL;
                changed = true;
            }
            if (!enabled) {
                requested = Mode.FULL;
                apply(Mode.FULL);
                return;
            }
            double height = Math.max(mc.player.getY(), mc.gameRenderer.mainCamera().position().y);
            boolean near = height >= 304 || (height >= 288 && active == Mode.FULL && !changed);
            if (requested == Mode.MODEL && mesh == null) mesh = loadMesh();
            apply(near ? Mode.FULL : requested);
            if (changed) {
                String message = switch (requested) {
                    case FULL -> "完整显示";
                    case HIDDEN -> "隐藏 Y≥320 方块";
                    case MODEL -> "行星发动机远景";
                };
                mc.player.sendOverlayMessage(Component.literal(message + (near && requested != Mode.FULL ? "（高空暂时完整显示）" : "")));
            }
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (active != Mode.MODEL) return;
            var camera = context.levelState().cameraRenderState;
            var pos = camera.pos;
            double far = camera.depthFar * 0.92;
            if (far <= 0) return;
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), RenderTypes.debugQuads(), (pose, vertices) -> {
                for (int i = 0; i < mesh.length;) {
                    int color = mesh[i++];
                    for (int j = 0; j < 4; j++) {
                        double x = mesh[i++] - pos.x, y = mesh[i++] - pos.y, z = mesh[i++] - pos.z;
                        // Compress distant geometry behind nearby terrain inside the camera far plane.
                        double distance = Math.sqrt(x*x + y*y + z*z);
                        double scale = distance <= far/2 ? 1 : far / distance * (1 - far / (4 * distance));
                        vertices.addVertex(pose, (float)(x*scale), (float)(y*scale), (float)(z*scale)).setColor(color);
                    }
                }
            });
        });
    }

    private static void apply(Mode mode) {
        if (active == mode) return;
        active = mode;
        var renderer = SodiumWorldRenderer.instanceNullable();
        if (renderer != null) renderer.scheduleTerrainUpdate();
    }

    private static int[] loadMesh() {
        try (var stream = EngineView.class.getResourceAsStream("/engine.bin")) {
            byte[] bytes = stream.readAllBytes();
            var input = new DataInputStream(new ByteArrayInputStream(bytes));
            int[] data = new int[bytes.length / 28 * 13];
            for (int i = 0; i < data.length;) {
                data[i++] = input.readInt();
                for (int j = 0; j < 12; j++) data[i++] = input.readShort();
            }
            return data;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
