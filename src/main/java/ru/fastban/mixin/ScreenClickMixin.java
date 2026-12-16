package ru.fastban.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.ClickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.fastban.FastBanClient;

/**
 * Перехватывает клики по внутренним кнопкам FastBan в чате (например, «[Выдать…]»).
 * Внутренняя команда-токен никогда не уходит на сервер: вместо неё открывается
 * окно подтверждения наказания.
 */
@Mixin(Screen.class)
public abstract class ScreenClickMixin {
    @Inject(
            method = "handleClickEvent(Lnet/minecraft/text/ClickEvent;Lnet/minecraft/client/MinecraftClient;Lnet/minecraft/client/gui/screen/Screen;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private static void fastban$handleChatClick(ClickEvent event, MinecraftClient client, Screen screen, CallbackInfo ci) {
        if (!(event instanceof ClickEvent.SuggestCommand suggest)) {
            return;
        }
        String command = suggest.command();
        if (command == null || !command.startsWith(FastBanClient.INTERNAL_CLICK_PREFIX)) {
            return;
        }
        FastBanClient mod = FastBanClient.getInstance();
        if (mod == null) {
            return;
        }
        ci.cancel();
        String action = command.substring(FastBanClient.INTERNAL_CLICK_PREFIX.length());
        client.execute(() -> mod.handleInternalClick(action));
    }
}
