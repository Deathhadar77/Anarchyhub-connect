package org.anarchyhub.connect;

import org.anarchyhub.connect.core.api.AnarchyHubClient;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.auth.TokenKind;
import org.anarchyhub.connect.core.auth.TokenStore;
import org.anarchyhub.connect.core.http.ApiTransport;
import org.anarchyhub.connect.core.model.User;
import org.anarchyhub.connect.ui.DashboardPanel;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Everything the mod holds onto between screens: the credentials, the API client and the
 * last known account.
 *
 * <p>No Minecraft types appear here, so both version targets share one session. The host
 * supplies a config directory at startup and the rest is version-neutral.
 */
public final class ModSession {

    public static final String DEFAULT_BASE_URL = "https://anarchyhub.org/api/v1";
    public static final String SITE_URL = "https://anarchyhub.org";

    private static ModSession instance;

    private final TokenStore tokens;
    private final ApiTransport transport;
    private final AnarchyHubClient client;

    private User account;
    private int unreadNotifications;
    private String lastProblem;

    private final Path configDirectory;

    private ModSession(Path configDirectory) {
        this.configDirectory = configDirectory;
        this.tokens = new TokenStore(configDirectory);
        this.tokens.load();
        this.transport = new ApiTransport(DEFAULT_BASE_URL);
        this.client = new AnarchyHubClient(transport);
    }

    /** Called once from the client entrypoint. */
    public static synchronized void start(Path configDirectory) {
        if (instance == null) {
            instance = new ModSession(configDirectory);
        }
    }

    public static ModSession get() {
        return instance;
    }

    public AnarchyHubClient client() {
        return client;
    }

    public TokenStore tokens() {
        return tokens;
    }

    public Optional<Credential> personal() {
        return tokens.get(TokenKind.PERSONAL);
    }

    public Optional<Credential> clan() {
        return tokens.get(TokenKind.CLAN);
    }

    public boolean connected() {
        return tokens.has(TokenKind.PERSONAL);
    }

    /**
     * Minecraft's screenshots folder, derived from the config folder's parent rather than
     * asked for separately, so the two client entrypoints need no extra wiring.
     */
    public Path screenshotsDirectory() {
        Path root = configDirectory.getParent();
        return root == null ? configDirectory.resolve("screenshots") : root.resolve("screenshots");
    }

    /** The signed-in account, or null before the first refresh has landed. */
    public User account() {
        return account;
    }

    public void setAccount(User account) {
        this.account = account;
        this.lastProblem = null;
    }

    public void setProblem(String problem) {
        this.lastProblem = problem;
    }

    public void setUnreadNotifications(int count) {
        this.unreadNotifications = count;
    }

    /**
     * Refreshes the signed-in account in the background.
     *
     * <p>Fire and forget by design: the dashboard draws whatever is known at the moment it
     * opens and picks up the answer on a later frame, so opening the screen never waits on
     * the network.
     */
    public void refreshAccount() {
        personal().ifPresent(credential -> client.me(credential).thenAccept(result -> {
            if (result.ok()) {
                result.value().ifPresent(this::setAccount);
            } else {
                setProblem(result.errorMessage());
            }
        }));
    }

    /** The dashboard's view of the current state. */
    public DashboardPanel.State dashboardState() {
        return new DashboardPanel.State(account, transport.lastRateLimit(), unreadNotifications,
                connected(), lastProblem);
    }
}
