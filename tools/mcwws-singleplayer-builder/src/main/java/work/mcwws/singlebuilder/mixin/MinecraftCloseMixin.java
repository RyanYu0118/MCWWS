package work.mcwws.singlebuilder.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import work.mcwws.singlebuilder.BuilderMod;

@Mixin(Minecraft.class)
abstract class MinecraftCloseMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void mcwws$stopBuilderHttp(CallbackInfo ci) {
        BuilderMod.stopHttp();
    }
}
