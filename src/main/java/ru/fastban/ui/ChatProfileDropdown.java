package ru.fastban.ui;
import ru.fastban.i18n.Lang;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;
import ru.fastban.FastBanClient;
import ru.fastban.config.ConfigManager;
import ru.fastban.config.ServerProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * Выпадающий список профилей прямо в открытом чате (ChatScreen).
 * В шапке — активный профиль; по клику открывается список всех созданных профилей,
 * пункт «Добавить профиль» и «Вопрос по правилам».
 */
public final class ChatProfileDropdown {
    private static final int ROW_HEIGHT = 14;

    private boolean open;
    private int scroll;
    private int headerX;
    private int headerY;
    private int headerWidth;
    private int headerHeight = 14;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int visibleRows;
    private int totalRows;
    private List<Entry> cachedEntries;
    private int cachedRevision = -1;

    private record Entry(String kind, String label, ServerProfile profile, int color) {
    }

    public void reset() {
        this.open = false;
        this.scroll = 0;
        this.visibleRows = 0;
        this.totalRows = 0;
        this.cachedEntries = null;
    }

    private List<Entry> entriesFor(ConfigManager manager) {
        int revision = manager.getProfilesRevision();
        if (this.cachedEntries == null || this.cachedRevision != revision) {
            List<ServerProfile> profiles = manager.getProfiles();
            List<Entry> built = new ArrayList<>(profiles.size() + 2);
            for (ServerProfile profile : profiles) {
                built.add(new Entry("profile", profile.profileName, profile, Colors.TEXT));
            }
            built.add(new Entry("add", Lang.tr("+ Добавить профиль"), null, Colors.GREEN));
            built.add(new Entry("ask", Lang.tr("Вопрос по правилам"), null, Colors.ACCENT));
            this.cachedEntries = built;
            this.cachedRevision = revision;
        }
        return this.cachedEntries;
    }

    public void render(MinecraftClient client, DrawContext context, TextRenderer textRenderer,
                       int screenWidth, int screenHeight, int mouseX, int mouseY) {
        FastBanClient mod = FastBanClient.getInstance();
        if (mod == null || mod.getConfigManager() == null) {
            return;
        }
        ConfigManager manager = mod.getConfigManager();
        ServerProfile active = manager.getActiveProfile();
        String activeName = active == null || active.profileName == null || active.profileName.isBlank()
                ? Lang.tr("нет профиля") : active.profileName;

        String header = "FastBan · " + activeName + (this.open ? " ▲" : " ▼");
        int maxHeader = Math.max(120, Math.min(260, screenWidth - 12));
        String shownHeader = textRenderer.trimToWidth(header, maxHeader - 10);
        this.headerX = 6;
        this.headerY = 6;
        this.headerWidth = Math.max(120, Math.min(maxHeader, textRenderer.getWidth(shownHeader) + 12));
        this.headerHeight = 14;

        Draw.panel(context, this.headerX, this.headerY, this.headerWidth, this.headerHeight,
                Colors.PANEL_BG, this.open ? Colors.ACCENT : Colors.BORDER);
        context.drawText(textRenderer, shownHeader, this.headerX + 6, this.headerY + 3,
                this.open ? Colors.TEXT : Colors.TEXT_DIM, false);

        if (!this.open) {
            return;
        }

        List<Entry> entries = this.entriesFor(manager);
        this.totalRows = entries.size();
        this.rowHeight = ROW_HEIGHT;
        this.panelX = 6;
        this.panelY = this.headerY + this.headerHeight + 2;
        this.panelWidth = Math.max(this.headerWidth, 206);
        if (this.panelWidth > screenWidth - 12) {
            this.panelWidth = Math.max(80, screenWidth - 12);
        }
        int maxRows = Math.max(1, (screenHeight - this.panelY - 6) / ROW_HEIGHT);
        this.visibleRows = Math.min(this.totalRows, maxRows);
        int maxScroll = Math.max(0, this.totalRows - this.visibleRows);
        if (this.scroll > maxScroll) {
            this.scroll = maxScroll;
        }
        if (this.scroll < 0) {
            this.scroll = 0;
        }
        int panelHeight = this.visibleRows * ROW_HEIGHT + 4;
        Draw.panel(context, this.panelX, this.panelY, this.panelWidth, panelHeight, Colors.PANEL_BG, Colors.BORDER);

        boolean mouseInside = mouseX >= this.panelX && mouseX < this.panelX + this.panelWidth
                && mouseY >= this.panelY && mouseY < this.panelY + panelHeight;
        for (int row = 0; row < this.visibleRows; row++) {
            int index = this.scroll + row;
            if (index < 0 || index >= entries.size()) {
                continue;
            }
            Entry entry = entries.get(index);
            int rowY = this.panelY + 2 + row * ROW_HEIGHT;
            boolean hover = mouseInside && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
            if (hover) {
                context.fill(this.panelX + 2, rowY, this.panelX + this.panelWidth - 2, rowY + ROW_HEIGHT,
                        Colors.opaque(Colors.mix(Colors.opaque(Colors.PANEL_BG), Colors.TEXT, 0.08f)));
            }
            boolean isActive = entry.kind().equals("profile") && entry.profile() == active;
            String prefix = entry.kind().equals("profile") ? (isActive ? "● " : "○ ") : "  ";
            int color = isActive ? Colors.ACCENT : entry.color();
            String shown = textRenderer.trimToWidth(prefix + entry.label(), Math.max(10, this.panelWidth - 12));
            context.drawText(textRenderer, shown, this.panelX + 6, rowY + 3, color, false);
        }

        if (this.totalRows > this.visibleRows) {
            int trackX = this.panelX + this.panelWidth - 4;
            int trackY = this.panelY + 3;
            int trackHeight = panelHeight - 6;
            context.fill(trackX, trackY, trackX + 2, trackY + trackHeight, Colors.BORDER);
            int thumbHeight = Math.max(8, trackHeight * this.visibleRows / this.totalRows);
            int thumbMaxScroll = Math.max(1, this.totalRows - this.visibleRows);
            int thumbY = trackY + (trackHeight - thumbHeight) * this.scroll / thumbMaxScroll;
            context.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, Colors.ACCENT);
        }
    }

    private int rowHeight = ROW_HEIGHT;

    public boolean mouseClicked(MinecraftClient client, Screen chatScreen, double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        FastBanClient mod = FastBanClient.getInstance();
        if (mod == null || mod.getConfigManager() == null) {
            return false;
        }
        if (inside(mouseX, mouseY, this.headerX, this.headerY, this.headerWidth, this.headerHeight)) {
            this.open = !this.open;
            this.scroll = 0;
            return true;
        }
        if (!this.open) {
            return false;
        }
        int panelHeight = this.visibleRows * this.rowHeight + 4;
        if (inside(mouseX, mouseY, this.panelX, this.panelY, this.panelWidth, panelHeight)) {
            List<Entry> entries = this.entriesFor(mod.getConfigManager());
            int row = (int) ((mouseY - (this.panelY + 2)) / this.rowHeight);
            int index = this.scroll + row;
            if (mouseY >= this.panelY + 2 && row >= 0 && row < this.visibleRows && index >= 0 && index < entries.size()) {
                handleEntry(client, chatScreen, mod.getConfigManager(), entries.get(index));
            }
            return true;
        }
        // Клик мимо списка просто закрывает его и проходит в чат как обычно.
        this.open = false;
        this.scroll = 0;
        return false;
    }

    public boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
        if (!this.open || this.totalRows <= this.visibleRows) {
            return false;
        }
        int panelHeight = this.visibleRows * this.rowHeight + 4;
        if (!inside(mouseX, mouseY, this.panelX, this.panelY, this.panelWidth, panelHeight)) {
            return false;
        }
        int maxScroll = Math.max(0, this.totalRows - this.visibleRows);
        if (verticalAmount > 0) {
            this.scroll--;
        } else if (verticalAmount < 0) {
            this.scroll++;
        }
        this.scroll = Math.max(0, Math.min(maxScroll, this.scroll));
        return true;
    }

    public boolean keyPressed(int key) {
        if (this.open && key == GLFW.GLFW_KEY_ESCAPE) {
            this.open = false;
            return true;
        }
        return false;
    }

    private void handleEntry(MinecraftClient client, Screen chatScreen, ConfigManager manager, Entry entry) {
        this.open = false;
        this.scroll = 0;
        if ("profile".equals(entry.kind())) {
            manager.setActiveProfile(entry.profile().profileName);
            ru.fastban.chat.ChatOutput.sendNotice(FastBanClient.getInstance(), Lang.tr("Активный профиль: ") + entry.profile().profileName,
                    Colors.TEXT_DIM);
        } else if ("add".equals(entry.kind())) {
            ServerProfile created = manager.createProfile();
            manager.setActiveProfile(created.profileName);
            client.setScreen(new FastBanScreen(created));
        } else if ("ask".equals(entry.kind())) {
            client.setScreen(new FastBanScreen(chatScreen, true));
        }
    }

    private static boolean inside(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && x < rx + rw && y >= ry && y < ry + rh;
    }
}
