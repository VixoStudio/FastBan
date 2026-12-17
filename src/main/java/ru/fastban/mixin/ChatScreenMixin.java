package ru.fastban.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.input.KeyInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.fastban.FastBanClient;
import ru.fastban.ui.ChatProfileDropdown;

/**
 * В открытом чате:
 *  - рисует выпадающий список профилей FastBan и обрабатывает клики по нему;
 *  - ловит клик по сообщению с настроенным сочетанием (Shift+ЛКМ, клавиша или кнопка мыши)
 *    для проверки по правилам профиля.
 * Клики, которые поглотил список профилей, до ванильного чата не доходят.
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin {
    @Unique
    private boolean fastban$dropdownConsumed;
    @Inject(method = "init()V", at = @At("RETURN"))
    private void fastban$afterInit(CallbackInfo ci) {
        FastBanClient mod = FastBanClient.getInstance();
        if (mod != null && mod.getChatDropdown() != null) {
            mod.getChatDropdown().reset();
        }
    }

    @Inject(method = "render(Lnet/minecraft/client/gui/DrawContext;IIF)V", at = @At("TAIL"))
    private void fastban$afterRender(DrawContext context, int mouseX, int mouseY, float deltaTicks, CallbackInfo ci) {
        // Дропдаун рисуется в каждом кадре открытого чата: любая ошибка в нём не должна
        // ронять игру («Rendering screen»), поэтому глушим её и скрываем дропдаун.
        try {
            FastBanClient mod = FastBanClient.getInstance();
            if (mod == null || mod.getChatDropdown() == null) {
                return;
            }
            MinecraftClient client = MinecraftClient.getInstance();
            mod.getChatDropdown().render(client, context, client.textRenderer,
                    client.getWindow().getScaledWidth(), client.getWindow().getScaledHeight(), mouseX, mouseY);
        } catch (Throwable t) {
            FastBanClient mod = FastBanClient.getInstance();
            if (mod != null && mod.getChatDropdown() != null) {
                mod.getChatDropdown().reset();
            }
        }
    }

    @Inject(method = "mouseClicked(Lnet/minecraft/client/gui/Click;Z)Z", at = @At("HEAD"), cancellable = true)
    private void fastban$beforeMouseClicked(Click click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
        this.fastban$dropdownConsumed = false;
        try {
            FastBanClient mod = FastBanClient.getInstance();
            ChatProfileDropdown dropdown = mod == null ? null : mod.getChatDropdown();
            if (dropdown != null && dropdown.mouseClicked(MinecraftClient.getInstance(),
                    (ChatScreen) (Object) this, click.x(), click.y(), click.button())) {
                this.fastban$dropdownConsumed = true;
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
            FastBanClient mod = FastBanClient.getInstance();
            if (mod != null && mod.getChatDropdown() != null) {
                mod.getChatDropdown().reset();
            }
        }
    }

    @Inject(method = "mouseScrolled(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void fastban$beforeMouseScrolled(double mouseX, double mouseY, double horizontalAmount,
                                             double verticalAmount, CallbackInfoReturnable<Boolean> cir) {
        try {
            FastBanClient mod = FastBanClient.getInstance();
            ChatProfileDropdown dropdown = mod == null ? null : mod.getChatDropdown();
            if (dropdown != null && dropdown.mouseScrolled(mouseX, mouseY, verticalAmount)) {
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "keyPressed(Lnet/minecraft/client/input/KeyInput;)Z", at = @At("HEAD"), cancellable = true)
    private void fastban$beforeKeyPressed(KeyInput input, CallbackInfoReturnable<Boolean> cir) {
        try {
            FastBanClient mod = FastBanClient.getInstance();
            ChatProfileDropdown dropdown = mod == null ? null : mod.getChatDropdown();
            if (dropdown != null && dropdown.keyPressed(input.key())) {
                cir.setReturnValue(true);
            }
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "mouseClicked(Lnet/minecraft/client/gui/Click;Z)Z", at = @At("RETURN"))
    private void fastban$afterMouseClicked(Click click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
        boolean consumedByDropdown = this.fastban$dropdownConsumed;
        this.fastban$dropdownConsumed = false;
        if (consumedByDropdown || (cir.getReturnValueZ() && click.button() == 0)) {
            return;
        }
        try {
            FastBanClient mod = FastBanClient.getInstance();
            if (mod != null) {
                mod.getClickHandler().handleClick(click);
            }
        } catch (Throwable ignored) {
        }
    }
}
