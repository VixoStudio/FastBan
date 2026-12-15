package ru.fastban.mixin;

import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * Доступ к внутреннему состоянию ChatHud для точного определения строки чата
 * под курсором: видны только так строки, смещение скролла (scrolledLines),
 * масштаб чата (getChatScale), высота строки (getLineHeight) и ширина чата (getWidth).
 */
@Mixin(ChatHud.class)
public interface ChatHudAccessor {
    @Accessor("visibleMessages")
    List<ChatHudLine.Visible> getVisibleMessages();

    @Accessor("messages")
    List<ChatHudLine> getMessages();

    @Accessor("scrolledLines")
    int getScrolledLines();

    @Invoker("getChatScale")
    double invokeGetChatScale();

    @Invoker("getLineHeight")
    int invokeGetLineHeight();

    @Invoker("getWidth")
    int invokeGetWidth();
}
