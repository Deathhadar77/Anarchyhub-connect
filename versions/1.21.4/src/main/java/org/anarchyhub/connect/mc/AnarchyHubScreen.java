package org.anarchyhub.connect.mc;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.anarchyhub.connect.ui.Canvas;
import org.anarchyhub.connect.ui.Panel;

/**
 * Minecraft 1.21.4 host for a {@link Panel}.
 *
 * <p>Everything visible is decided in shared code; this class exists only because the drawing
 * type and the {@code Screen} constructor differ from 26.x. The whole of the difference is
 * here and in the matching class under versions/26.2.
 */
public final class AnarchyHubScreen extends Screen {

    /** Same asset as 26.x, reached through the name this version calls a resource path. */
    private static final ResourceLocation LOGO =
            ResourceLocation.fromNamespaceAndPath("anarchyhub_connect", "textures/gui/logo.png");
    private static final int LOGO_TEXTURE_SIZE = 128;

    private final Panel panel;

    public AnarchyHubScreen(Panel panel) {
        super(Component.literal("AnarchyHub"));
        this.panel = panel;
    }

    /**
     * Opens a panel. Shared code calls this rather than touching Minecraft itself, because
     * the method that shows a screen is named differently in 26.x.
     */
    public static void open(Panel panel) {
        net.minecraft.client.Minecraft.getInstance().setScreen(new AnarchyHubScreen(panel));
    }

    @Override
    protected void init() {
        super.init();
        panel.layout(width, height);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        panel.draw(new GuiGraphicsCanvas(graphics), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && panel.mouseClicked((int) mouseX, (int) mouseY)) {
            applyRequests();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean charTyped(char typed, int modifiers) {
        if (panel.charTyped(typed)) {
            applyRequests();
            return true;
        }
        return super.charTyped(typed, modifiers);
    }

    private static final int GLFW_MOD_CONTROL = 0x0002;
    private static final int GLFW_KEY_V = 86;

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (panel.mouseScrolled(scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW_KEY_V && (modifiers & GLFW_MOD_CONTROL) != 0) {
            if (panel.pasteText(
                    net.minecraft.client.Minecraft.getInstance().keyboardHandler.getClipboard())) {
                applyRequests();
                return true;
            }
        }
        if (panel.keyPressed(keyCode)) {
            applyRequests();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void applyRequests() {
        Panel next = panel.takeRequestedPanel();
        if (next != null) {
            minecraft.setScreen(new AnarchyHubScreen(next));
            return;
        }
        if (panel.takeCloseRequest()) {
            onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Adapts 1.21.4's immediate-mode graphics to the shared drawing vocabulary. */
    private final class GuiGraphicsCanvas implements Canvas {
        private final GuiGraphics graphics;

        private GuiGraphicsCanvas(GuiGraphics graphics) {
            this.graphics = graphics;
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
            graphics.fill(x1, y1, x2, y2, argb);
        }

        @Override
        public void text(String value, int x, int y, int argb) {
            graphics.drawString(font, value, x, y, argb, false);
        }

        @Override
        public int textWidth(String value) {
            return font.width(value);
        }

        @Override
        public int lineHeight() {
            return font.lineHeight;
        }

        @Override
        public void logo(int x, int y, int size) {
            // Same twelve arguments as the 26.2 host in the same order. Only the first differs:
            // this version picks the draw mode with a RenderType function where 26.x names a
            // RenderPipeline, which is the whole of the difference between the two.
            graphics.blit(RenderType::guiTextured, LOGO, x, y, 0f, 0f, size, size,
                    LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE);
        }
    }
}
