package io.github.emipatternizerfix.mixin;

import io.github.emipatternizerfix.TopDownPatternizer;
import io.github.linkfgfgui.emi_patternizer.Patternize;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Patternize.class, remap = false)
public class PatternizeMixin {
    @Inject(method = "onKeyPressed", at = @At("HEAD"), cancellable = true)
    private static void emiPatternizerFix$onKeyPressed(ScreenEvent.KeyPressed.Post event, CallbackInfo ci) {
        if (TopDownPatternizer.handleKeyPressed(event)) {
            ci.cancel();
        }
    }
}
