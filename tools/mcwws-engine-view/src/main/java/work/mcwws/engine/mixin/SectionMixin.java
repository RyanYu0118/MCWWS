package work.mcwws.engine.mixin;

import work.mcwws.engine.EngineView;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.lists.VisibleChunkCollector", remap = false)
abstract class SectionMixin {
    @Inject(method = "visit(III)V", at = @At("HEAD"), cancellable = true)
    private void filterSection(int x, int y, int z, CallbackInfo ci) {
        if (y >= 20 && EngineView.hideHighSections()) ci.cancel();
    }
}

