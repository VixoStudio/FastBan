package ru.fastban.mixin;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.screen.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.fastban.FastBanClient;

/**
 * Перехватывает клики ЛКМ в открытом чате. Обрабатываем только клики,
 * которые ванилла не поглотила (не клик по ссылке, подсказке или полю ввода).
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
    @Inject(method = "mouseClicked(Lnet/minecraft/client/gui/Click;Z)Z", at = @At("RETURN"))
    private void fastban$afterMouseClicked(Click click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || click.button() != 0) {
            return;
        }
        FastBanClient mod = FastBanClient.getInstance();
        if (mod != null) {
            mod.getClickHandler().handleClick(click.x(), click.y());
        }
    }
}
