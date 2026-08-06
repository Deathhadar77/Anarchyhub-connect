package org.anarchyhub.connect.mc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.anarchyhub.connect.ui.Canvas;
import org.anarchyhub.connect.ui.Panel;

/**
 * Minecraft 26.2 host for a {@link Panel}.
 *
 * <p>26.1 replaced immediate-mode GUI drawing with an extract-then-render pipeline: there is
 * no {@code GuiGraphics}, screens contribute to a render state through
 * {@code GuiGraphicsExtractor}, and {@code Screen} now takes its client and font at
 * construction. This class absorbs all of that. The panel it hosts is the same object the
 * 1.21.4 build draws.
 */
public final class AnarchyHubScreen extends Screen {

    /** 26.x renamed {@code ResourceLocation} to {@code Identifier}; the asset path is shared. */
    private static final Identifier LOGO =
            Identifier.fromNamespaceAndPath("anarchyhub_connect", "textures/gui/logo.png");
    private static final int LOGO_TEXTURE_SIZE = 128;

    private final Panel panel;

    public AnarchyHubScreen(Panel panel) {
        super(Minecraft.getInstance(), Minecraft.getInstance().font,
                Component.literal("AnarchyHub"));
        this.panel = panel;
    }

    /**
     * Opens a panel. Shared code calls this rather than touching Minecraft itself, because
     * {@code setScreen} became {@code setScreenAndShow} in 26.x.
     */
    public static void open(Panel panel) {
        Minecraft.getInstance().setScreenAndShow(new AnarchyHubScreen(panel));
    }

    @Override
    protected void init() {
        super.init();
        panel.layout(width, height);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY,
                                   float partialTick) {
        panel.draw(new ExtractorCanvas(extractor), mouseX, mouseY);
    }

    // 26.x also replaced the loose input parameters with event records, so these three
    // signatures differ from the 1.21.4 host as well.
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && panel.mouseClicked((int) event.x(), (int) event.y())) {
            applyRequests();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (panel.charTyped((char) event.codepoint())) {
            applyRequests();
            return true;
        }
        return super.charTyped(event);
    }

    private static final int GLFW_MOD_CONTROL = 0x0002;
    private static final int GLFW_KEY_V = 86;

    // One of the few input methods that kept its signature across the 26.1 rewrite.
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (panel.mouseScrolled(scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW_KEY_V && (event.modifiers() & GLFW_MOD_CONTROL) != 0) {
            if (panel.pasteText(Minecraft.getInstance().keyboardHandler.getClipboard())) {
                applyRequests();
                return true;
            }
        }
        if (panel.keyPressed(event.key())) {
            applyRequests();
            return true;
        }
        return super.keyPressed(event);
    }

    private void applyRequests() {
        Panel next = panel.takeRequestedPanel();
        if (next != null) {
            Minecraft.getInstance().setScreenAndShow(new AnarchyHubScreen(next));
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

    /** Adapts 26.x's render-state extractor to the shared drawing vocabulary. */
    private final class ExtractorCanvas implements Canvas {
        private final GuiGraphicsExtractor extractor;

        private ExtractorCanvas(GuiGraphicsExtractor extractor) {
            this.extractor = extractor;
        }

        @Override
        public void fill(int x1, int y1, int x2, int y2, int argb) {
            extractor.fill(x1, y1, x2, y2, argb);
        }

        @Override
        public void text(String value, int x, int y, int argb) {
            extractor.text(getFont(), value, x, y, argb, false);
        }

        @Override
        public int textWidth(String value) {
            return getFont().width(value);
        }

        @Override
        public int lineHeight() {
            return getFont().lineHeight;
        }

        @Override
        public void logo(int x, int y, int size) {
            // The twelve argument blit is the one that scales: the pair after the destination
            // size is the region of the texture to read. The shorter overload reuses the
            // destination size for both, which would sample a 20x20 corner of the artwork.
            extractor.blit(RenderPipelines.GUI_TEXTURED, LOGO, x, y, 0f, 0f, size, size,
                    LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE, LOGO_TEXTURE_SIZE);
        }
    }
}
