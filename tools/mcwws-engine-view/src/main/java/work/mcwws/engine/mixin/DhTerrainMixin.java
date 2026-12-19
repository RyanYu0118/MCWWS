package work.mcwws.engine.mixin;

import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import work.mcwws.engine.EngineView;

@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.ColumnRenderBufferBuilder", remap = false)
abstract class DhTerrainMixin {
    @ModifyVariable(method = "addRenderDataPointToBuilder", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static long clipSpan(long point, IClientLevelWrapper level) {
        if (!EngineView.hideHighSections()) return point;
        int cutoff = 320 - level.getMinHeight();
        if (RenderDataPointUtil.getYMax(point) <= cutoff) return point;
        int top = Math.max(RenderDataPointUtil.getYMin(point), cutoff);
        // DH returns early for zero-height spans. Preserve the other packed attributes.
        return (point & ~RenderDataPointUtil.MAX_Y_SHIFTED_MASK)
                | ((long) top << RenderDataPointUtil.MAX_Y_SHIFT);
    }
}
