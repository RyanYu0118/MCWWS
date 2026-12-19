package work.mcwws.engine.mixin;

import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.core.render.RenderParam;
import java.util.concurrent.locks.ReentrantLock;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import work.mcwws.engine.EngineView;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.render.renderer.BeaconRenderHandler", remap = false)
abstract class DhBeaconBeamMixin {
    @Shadow @Final private ReentrantLock updateLock;
    @Unique private boolean engineViewClippedBeams;
    @Shadow private void repopulateRenderGroup(double x, double z, boolean async) {
        throw new AssertionError();
    }

    @Inject(method = "beforeRender", at = @At("HEAD"))
    private void refreshBeams(DhApiRenderParam param, CallbackInfo ci) {
        boolean clipped = EngineView.hideHighSections();
        if (clipped == engineViewClippedBeams || !updateLock.tryLock()) return;
        try {
            var camera = ((RenderParam) param).exactCameraPosition;
            repopulateRenderGroup(camera.x, camera.z, false);
            engineViewClippedBeams = clipped;
        } finally {
            updateLock.unlock();
        }
    }

    @Redirect(method = "repopulateRenderGroup", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/api/interfaces/render/IDhApiRenderableBoxGroup;add(Ljava/lang/Object;)Z"))
    private boolean clipBeamBox(IDhApiRenderableBoxGroup group, Object value) {
        var box = (DhApiRenderableBox) value;
        // DH beacon box group origins have Y=0.
        if (EngineView.hideHighSections()) {
            if (box.minPos.y >= 320) return false;
            box.maxPos.y = Math.min(box.maxPos.y, 320.0);
        }
        return group.add(box);
    }
}
