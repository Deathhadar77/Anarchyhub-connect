package org.anarchyhub.connect;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.anarchyhub.connect.mc.AnarchyHubScreen;
import org.anarchyhub.connect.ui.DashboardPanel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint: starts the session and binds the key that opens the dashboard.
 *
 * <p>This is client-only. Nothing here registers a packet, a block or a server-side handler,
 * so an ordinary multiplayer server neither needs the mod nor can tell it is installed — and
 * the token never leaves this machine except to AnarchyHub over HTTPS.
 */
public final class ClientEntry implements ClientModInitializer {

    public static final String MOD_ID = "anarchyhub_connect";
    private static final Logger LOG = LoggerFactory.getLogger("AnarchyHub Connect");

    private static net.minecraft.client.KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        ModSession.start(FabricLoader.getInstance().getConfigDir());

        openKey = KeyBindingHelper.registerKeyBinding(new net.minecraft.client.KeyMapping(
                "key." + MOD_ID + ".open",
                com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM,
                com.mojang.blaze3d.platform.InputConstants.KEY_H,
                "key.categories." + MOD_ID));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // consumeClick drains the queue, so holding the key does not stack screens.
            while (openKey.consumeClick()) {
                if (client.screen == null) {
                    openDashboard();
                }
            }
        });

        registerCommands();

        // The token is never written here, at any level. Only its prefix is ever printable.
        LOG.info("AnarchyHub Connect ready. Press H to open.");
    }

    /**
     * Registers {@code /post}.
     *
     * <p>A client command, so typing it sends no chat packet: the words go to AnarchyHub and
     * never to the Minecraft server. The trade is that this name wins over a server command
     * spelled the same way, which is worth knowing before playing somewhere that has one.
     *
     * <p>Fabric's builder is {@code ClientCommandManager} here and {@code ClientCommands} in
     * 26.x. The method shapes are identical, so that name and the chat types are the whole of
     * the difference from the 26.2 entrypoint.
     */
    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommandManager.literal("post")
                        .executes(ctx -> {
                            ctx.getSource().sendError(Component.literal(PostCommand.usage()));
                            return 1;
                        })
                        .then(ClientCommandManager.argument("content",
                                        StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    post(ctx.getSource(),
                                            StringArgumentType.getString(ctx, "content"));
                                    return 1;
                                }))));
    }

    private static void post(FabricClientCommandSource source, String content) {
        PostCommand.run(content, (message, error) ->
                // The answer arrives on a network thread; chat may only be touched on the
                // client thread, so it is handed back rather than written where it lands.
                Minecraft.getInstance().execute(() -> {
                    if (error) {
                        source.sendError(Component.literal(message));
                    } else {
                        source.sendFeedback(Component.literal(message));
                    }
                }));
    }

    /** Opens the dashboard and kicks off a background refresh of the account. */
    public static void openDashboard() {
        ModSession session = ModSession.get();
        if (session == null) {
            return;
        }
        if (session.connected()) {
            session.refreshAccount();
        }
        AnarchyHubScreen.open(new DashboardPanel(session.dashboardState()));
    }
}
