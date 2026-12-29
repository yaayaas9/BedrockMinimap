package yousef.minimap.mixin;

import org.geysermc.geyser.session.auth.BedrockClientData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yousef.minimap.DeviceMemory;

@Mixin(value = BedrockClientData.class, remap = false)
public abstract class BedrockClientDataMixin implements DeviceMemory {
    @Unique
    private transient int minimap$tier;

    /** Geyser passes null here later, when it is done with the text. */
    @Inject(method = "setOriginalString", at = @At("HEAD"), require = 0)
    private void minimap$remember(String login, CallbackInfo ci) {
        if (login != null) {
            minimap$tier = DeviceMemory.read(login);
        }
    }

    @Override
    public int minimap$memoryTier() {
        return minimap$tier;
    }
}
