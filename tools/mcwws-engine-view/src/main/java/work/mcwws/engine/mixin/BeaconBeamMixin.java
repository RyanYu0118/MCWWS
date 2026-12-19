package work.mcwws.engine.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.state.BeaconRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import work.mcwws.engine.EngineView;

@Mixin(BeaconRenderer.class)
abstract class BeaconBeamMixin {
    @Shadow
    private static void submitBeaconBeam(PoseStack pose, SubmitNodeCollector collector,
            float radius, float time, int offset, int height, int color) {
        throw new AssertionError();
    }

    @Redirect(method = "submit(Lnet/minecraft/client/renderer/blockentity/state/BeaconRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BeaconRenderer;submitBeaconBeam(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;FFIII)V"))
    private void clipBeam(PoseStack pose, SubmitNodeCollector collector, float radius, float time,
            int offset, int height, int color, BeaconRenderState state, PoseStack originalPose,
            SubmitNodeCollector originalCollector, CameraRenderState camera) {
        if (EngineView.hideHighSections()) {
            height = Math.min(height, 320 - state.blockPos.getY() - offset);
        }
        if (height > 0) submitBeaconBeam(pose, collector, radius, time, offset, height, color);
    }
}
