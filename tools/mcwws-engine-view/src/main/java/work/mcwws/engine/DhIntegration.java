package work.mcwws.engine;

import com.seibel.distanthorizons.api.DhApi;

final class DhIntegration {
    private DhIntegration() {}

    static boolean requestRebuild() {
        var renderer = DhApi.Delayed.renderProxy;
        return renderer != null && renderer.clearRenderDataCache().success;
    }
}

