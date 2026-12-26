package io.github.emipatternizerfix.mixin;

import io.github.linkfgfgui.emi_patternizer.Patternize;
import io.github.linkfgfgui.emi_patternizer.intergrated.Api;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public class AbstractContainerScreenCloseMixin {
    @Inject(method = "onClose", at = @At("HEAD"), cancellable = true)
    private void emiPatternizerFix$preventCloseWhileOperating(CallbackInfo ci) {
        Screen self = (Screen) (Object) this;
        if (Patternize.operating && Api.isValidEncodingScreen(self)) {
            ci.cancel();
        }
    }
}
