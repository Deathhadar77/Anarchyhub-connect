package org.anarchyhub.connect;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.anarchyhub.connect.mc.AnarchyHubScreen;
import org.anarchyhub.connect.ui.DashboardPanel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entrypoint for Minecraft 26.2.
 *
 * <p>Separate from the 1.21.4 entrypoint because the key binding API moved as well: Fabric
 * renamed the module from key-binding to key-mapping, and Minecraft's key categories became
 * objects rather than translation keys.
 *
 * <p>Client-only. Nothing here registers a packet or a server-side handler, so an ordinary
 * multiplayer server neither needs the mod nor can tell it is installed, and the token never
 * leaves this machine except to AnarchyHub over HTTPS.
 */
public final class ClientEntry implements ClientModInitializer {

    public static final String MOD_ID = "anarchyhub_connect";
    private static final Logger LOG = LoggerFactory.getLogger("AnarchyHub Connect");

    private static KeyMapping openKey;

    @Override
    public void onInitializeClient() {
        ModSession.start(FabricLoader.getInstance().getConfigDir());

        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key." + MOD_ID + ".open",
                InputConstants.Type.KEYSYM,
                InputConstants.KEY_H,
                KeyMapping.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // consumeClick drains the queue, so holding the key does not stack screens.
            while (openKey.consumeClick()) {
                openDashboard();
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
     * <p>26.x renamed Fabric's builder from {@code ClientCommandManager} to
     * {@code ClientCommands}. The method shapes are identical, so this differs from the
     * 1.21.4 entrypoint by that name and the chat types alone.
     */
    private static void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                dispatcher.register(ClientCommands.literal("post")
                        .executes(ctx -> {
                            ctx.getSource().sendError(Component.literal(PostCommand.usage()));
                            return 1;
                        })
                        .then(ClientCommands.argument("content", StringArgumentType.greedyString())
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
