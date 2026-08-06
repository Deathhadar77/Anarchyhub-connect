package org.anarchyhub.connect.core.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.auth.Scope;
import org.anarchyhub.connect.core.auth.TokenKind;
import org.anarchyhub.connect.core.http.ApiErrorKind;
import org.anarchyhub.connect.core.http.ApiResult;
import org.anarchyhub.connect.core.http.ApiTransport;
import org.anarchyhub.connect.core.http.RateLimitInfo;
import org.anarchyhub.connect.core.json.Json;
import org.anarchyhub.connect.core.model.ApplicationStatus;
import org.anarchyhub.connect.core.model.Clan;
import org.anarchyhub.connect.core.model.ClanData;
import org.anarchyhub.connect.core.model.Directory;
import org.anarchyhub.connect.core.model.Page;
import org.anarchyhub.connect.core.model.Post;
import org.anarchyhub.connect.core.model.Social;
import org.anarchyhub.connect.core.model.User;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Every documented AnarchyHub endpoint, as one typed method each.
 *
 * <p>This is the only place endpoint paths appear. Screens name a method; they never build a
 * URL, and they never see a {@link JsonObject}.
 *
 * <p>Each method states the token kind its endpoint requires and refuses a mismatch locally.
 * The server would answer a mismatch with a 403 naming a missing scope, which is correct but
 * costs a request and reads as a permissions problem when it is really the wrong credential.
 */
public final class AnarchyHubClient {

    /** The API's own ceiling. Asking for more is refused rather than silently clamped. */
    public static final int MAX_PAGE_SIZE = 200;
    public static final int DEFAULT_PAGE_SIZE = 100;
    /** The leaderboard is the one endpoint with a lower cap; over 25 returns 25. */
    public static final int MAX_LEADERBOARD_SIZE = 25;
    /** Documented ceiling on a post body, checked here so a long one fails before it is sent. */
    public static final int MAX_POST_LENGTH = 3000;
    /** A comment is shorter than a post, and the API says so rather than sharing the ceiling. */
    public static final int MAX_COMMENT_LENGTH = 1000;
    /** Documented ceiling on an upload. */
    public static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    public static final int MIN_POLL_OPTIONS = 2;
    public static final int MAX_POLL_OPTIONS = 4;
    public static final int MAX_POLL_OPTION_LENGTH = 80;

    private final ApiTransport transport;

    public AnarchyHubClient(ApiTransport transport) {
        this.transport = transport;
    }

    public ApiTransport transport() {
        return transport;
    }

    // ---------------------------------------------------------------- your account

    /** {@code GET /me} — scope {@link Scope#ME_READ}. */
    public CompletableFuture<ApiResult<User>> me(Credential credential) {
        return get(credential, TokenKind.PERSONAL, "/me", Map.of(), User::fromEnvelope);
    }

    /** {@code GET /me/reputation} — scope {@link Scope#ME_READ}. Includes the flagged count. */
    public CompletableFuture<ApiResult<Directory.Reputation>> myReputation(Credential credential) {
        return get(credential, TokenKind.PERSONAL, "/me/reputation", Map.of(),
                Directory.Reputation::from);
    }

    /**
     * {@code PATCH /me} — scope {@link Scope#ME_WRITE}.
     *
     * <p>Sends only what changed. A null argument means "leave alone"; to clear the bio,
     * pass an empty string, which is sent as JSON null exactly as the API documents.
     */
    public CompletableFuture<ApiResult<User>> updateProfile(Credential credential,
                                                            String bio, List<String> skills) {
        JsonObject body = new JsonObject();
        if (bio != null) {
            if (bio.isEmpty()) {
                body.add("bio", com.google.gson.JsonNull.INSTANCE);
            } else {
                body.addProperty("bio", bio);
            }
        }
        if (skills != null) {
            JsonArray array = new JsonArray();
            skills.forEach(array::add);
            body.add("skills", array);
        }
        if (body.size() == 0) {
            return completed(ApiResult.success(null, transport.lastRateLimit()));
        }
        return patch(credential, TokenKind.PERSONAL, "/me", body, User::fromEnvelope);
    }

    /**
     * {@code POST /me/posts} — scope {@link Scope#ME_POSTS_WRITE}. Returns 201.
     *
     * <p>Identical in every respect to posting from the website: same length rules, same spam
     * and repeat guards, same moderation, same six-an-hour ceiling on the same counter. A
     * token is a more convenient way to post, not a second allowance, and both write scopes
     * need a confirmed email address on the account.
     *
     * @param imageUrl a path returned by {@link #uploadImage}, or a link to an image hosted
     *                 elsewhere. Pass the path exactly as given: turning it back into a full
     *                 anarchyhub.org URL files your own upload as a stranger's image.
     */
    public CompletableFuture<ApiResult<Post>> createPost(Credential credential, String content,
                                                         String imageUrl) {
        return createPost(credential, content, imageUrl, List.of(), 0);
    }

    /**
     * As {@link #createPost(Credential, String, String)}, with a poll.
     *
     * @param pollOptions two to four answers of up to 80 characters. Empty for no poll.
     * @param pollMinutes how long the poll stays open; must be positive when there are options.
     */
    public CompletableFuture<ApiResult<Post>> createPost(Credential credential, String content,
                                                         String imageUrl, List<String> pollOptions,
                                                         int pollMinutes) {
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                    "A post needs some text.", transport.lastRateLimit()));
        }
        if (trimmed.length() > MAX_POST_LENGTH) {
            return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                    "A post is at most " + MAX_POST_LENGTH + " characters. That one is "
                            + trimmed.length() + ".", transport.lastRateLimit()));
        }
        JsonObject body = new JsonObject();
        body.addProperty("content", trimmed);
        if (imageUrl != null && !imageUrl.isBlank()) {
            body.addProperty("imageUrl", imageUrl);
        }

        List<String> answers = pollOptions == null ? List.of() : pollOptions.stream()
                .filter(option -> option != null && !option.isBlank())
                .map(String::trim)
                .toList();
        if (!answers.isEmpty()) {
            // Checked here so an incomplete poll never costs one of the six posts an hour.
            if (answers.size() < MIN_POLL_OPTIONS || answers.size() > MAX_POLL_OPTIONS) {
                return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                        "A poll needs between " + MIN_POLL_OPTIONS + " and " + MAX_POLL_OPTIONS
                                + " options.", transport.lastRateLimit()));
            }
            if (answers.stream().anyMatch(option -> option.length() > MAX_POLL_OPTION_LENGTH)) {
                return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                        "A poll option is at most " + MAX_POLL_OPTION_LENGTH + " characters.",
                        transport.lastRateLimit()));
            }
            if (pollMinutes <= 0) {
                return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                        "A poll needs a positive number of minutes.", transport.lastRateLimit()));
            }
            JsonArray options = new JsonArray();
            answers.forEach(options::add);
            JsonObject poll = new JsonObject();
            poll.add("options", options);
            poll.addProperty("minutes", pollMinutes);
            body.add("poll", poll);
        }

        return post(credential, TokenKind.PERSONAL, "/me/posts", body, Post::fromEnvelope);
    }

    /**
     * {@code POST /me/media} — scope {@link Scope#ME_MEDIA_WRITE}. Returns 201.
     *
     * <p>Answers with the path to hand to {@link #createPost} as {@code imageUrl}. Everything
     * is converted to WebP and resized to fit 2048px, which also strips whatever metadata the
     * original was carrying — worth knowing, since Minecraft screenshots are large.
     */
    public CompletableFuture<ApiResult<String>> uploadImage(Credential credential, byte[] image,
                                                            String contentType) {
        ApiResult<String> mismatch = checkKind(credential, TokenKind.PERSONAL);
        if (mismatch != null) {
            return completed(mismatch);
        }
        return transport.postBytes(credential, "/me/media", image, contentType)
                .thenApply(result -> mapResult(result, data -> Json.string(data, "url")));
    }

    /** {@code GET /me/posts} — scope {@link Scope#ME_POSTS}. */
    public CompletableFuture<ApiResult<Page<Post>>> myPosts(Credential credential,
                                                            String cursor, int limit) {
        return get(credential, TokenKind.PERSONAL, "/me/posts", pageQuery(cursor, limit),
                pageOf(Post::from));
    }

    /** {@code GET /me/feed} — scope {@link Scope#ME_FEED}. Hidden posts are absent, not marked. */
    public CompletableFuture<ApiResult<Page<Post>>> feed(Credential credential,
                                                         String cursor, int limit) {
        return get(credential, TokenKind.PERSONAL, "/me/feed", pageQuery(cursor, limit),
                pageOf(Post::from));
    }

    /** {@code GET /me/notifications} — scope {@link Scope#ME_NOTIFICATIONS}. */
    public CompletableFuture<ApiResult<Page<Social.Notification>>> notifications(
            Credential credential, String cursor, int limit, boolean unreadOnly) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (unreadOnly) {
            query.put("unreadOnly", "true");
        }
        return get(credential, TokenKind.PERSONAL, "/me/notifications", query,
                pageOf(Social.Notification::from));
    }

    /**
     * {@code PATCH /me/notifications} — scope {@link Scope#ME_NOTIFICATIONS_WRITE}.
     *
     * <p>Returns how many rows were actually updated. Ids belonging to somebody else are
     * ignored by the server rather than refused, so a smaller number than requested is a
     * normal outcome and not an error.
     */
    public CompletableFuture<ApiResult<Integer>> markNotificationsRead(Credential credential,
                                                                       List<String> ids) {
        JsonObject body = new JsonObject();
        JsonArray array = new JsonArray();
        ids.stream().limit(MAX_PAGE_SIZE).forEach(array::add);
        body.add("ids", array);
        return patch(credential, TokenKind.PERSONAL, "/me/notifications", body,
                data -> Json.integer(data, "updated", 0));
    }

    /** {@code PATCH /me/notifications} with {@code all=true}. */
    public CompletableFuture<ApiResult<Integer>> markAllNotificationsRead(Credential credential) {
        JsonObject body = new JsonObject();
        body.addProperty("all", true);
        return patch(credential, TokenKind.PERSONAL, "/me/notifications", body,
                data -> Json.integer(data, "updated", 0));
    }

    /** {@code GET /me/connections} — scope {@link Scope#ME_CONNECTIONS}. Who you follow. */
    public CompletableFuture<ApiResult<Page<Social.Connection>>> myConnections(
            Credential credential, String cursor, int limit) {
        return get(credential, TokenKind.PERSONAL, "/me/connections", pageQuery(cursor, limit),
                pageOf(Social.Connection::from));
    }

    /** {@code GET /me/clans} — scope {@link Scope#ME_CLANS}. */
    public CompletableFuture<ApiResult<Page<ClanData.Membership>>> myClans(
            Credential credential, String cursor, int limit, boolean includeFormer) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (includeFormer) {
            query.put("includeFormer", "true");
        }
        return get(credential, TokenKind.PERSONAL, "/me/clans", query,
                pageOf(ClanData.Membership::from));
    }

    /** {@code GET /me/vouches} — scope {@link Scope#ME_VOUCHES}. Includes unverified ones. */
    public CompletableFuture<ApiResult<Page<ClanData.Vouch>>> myVouches(Credential credential,
                                                                        String cursor, int limit) {
        return get(credential, TokenKind.PERSONAL, "/me/vouches", pageQuery(cursor, limit),
                pageOf(ClanData.Vouch::fromJson));
    }

    /** {@code GET /me/applications} — scope {@link Scope#ME_APPLICATIONS}. */
    public CompletableFuture<ApiResult<Page<ClanData.Application>>> myApplications(
            Credential credential, String cursor, int limit) {
        return get(credential, TokenKind.PERSONAL, "/me/applications", pageQuery(cursor, limit),
                pageOf(ClanData.Application::from));
    }

    // ------------------------------------------------------------- clan integration

    /** {@code GET /clan} — scope {@link Scope#CLAN_READ}. */
    public CompletableFuture<ApiResult<Clan>> clan(Credential credential) {
        return get(credential, TokenKind.CLAN, "/clan", Map.of(), Clan::fromEnvelope);
    }

    /** {@code GET /clan/members} — scope {@link Scope#ROSTER_READ}. */
    public CompletableFuture<ApiResult<Page<ClanData.Membership>>> clanMembers(
            Credential credential, String cursor, int limit, boolean includeFormer) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (includeFormer) {
            query.put("includeFormer", "true");
        }
        return get(credential, TokenKind.CLAN, "/clan/members", query,
                pageOf(ClanData.Membership::from));
    }

    /** {@code GET /clan/applications} — scope {@link Scope#APPLICATIONS_READ}. */
    public CompletableFuture<ApiResult<Page<ClanData.Application>>> clanApplications(
            Credential credential, String cursor, int limit, ApplicationStatus status) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (status != null && status != ApplicationStatus.UNKNOWN) {
            query.put("status", status.name());
        }
        return get(credential, TokenKind.CLAN, "/clan/applications", query,
                pageOf(ClanData.Application::from));
    }

    /**
     * {@code PATCH /clan/applications/{id}} — scope {@link Scope#APPLICATIONS_WRITE}.
     *
     * <p>An illegal move is a 409 whose message names both states. No reviewer is recorded,
     * because a token is not a person.
     */
    public CompletableFuture<ApiResult<ClanData.Application>> moveApplication(
            Credential credential, String applicationId, ApplicationStatus target) {
        JsonObject body = new JsonObject();
        body.addProperty("status", target.name());
        return patch(credential, TokenKind.CLAN, "/clan/applications/" + applicationId, body,
                ClanData.Application::fromEnvelope);
    }

    /** {@code GET /clan/events} — scope {@link Scope#EVENTS_READ}. */
    public CompletableFuture<ApiResult<Page<ClanData.Event>>> clanEvents(
            Credential credential, String cursor, int limit, boolean upcomingOnly) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (upcomingOnly) {
            query.put("upcoming", "true");
        }
        return get(credential, TokenKind.CLAN, "/clan/events", query, pageOf(ClanData.Event::from));
    }

    /** {@code GET /clan/vouches} — scope {@link Scope#VOUCHES_READ}. */
    public CompletableFuture<ApiResult<Page<ClanData.Vouch>>> clanVouches(Credential credential,
                                                                          String cursor, int limit) {
        return get(credential, TokenKind.CLAN, "/clan/vouches", pageQuery(cursor, limit),
                pageOf(ClanData.Vouch::fromJson));
    }

    // -------------------------------------------------------------------- directory
    // Shared scopes: either kind of token opens these.

    /** {@code GET /users/{handle}} — scope {@link Scope#DIRECTORY_READ}. */
    public CompletableFuture<ApiResult<User>> user(Credential credential, String handle) {
        return get(credential, null, "/users/" + encodeSegment(handle), Map.of(), User::fromEnvelope);
    }

    /** {@code GET /users/{handle}/vouches} — verified, unflagged vouches only. */
    public CompletableFuture<ApiResult<Page<ClanData.Vouch>>> userVouches(
            Credential credential, String handle, String cursor, int limit) {
        return get(credential, null, "/users/" + encodeSegment(handle) + "/vouches",
                pageQuery(cursor, limit), pageOf(ClanData.Vouch::fromJson));
    }

    /** {@code GET /users/{handle}/reputation} — no flagged count for anybody but yourself. */
    public CompletableFuture<ApiResult<Directory.Reputation>> userReputation(Credential credential,
                                                                             String handle) {
        return get(credential, null, "/users/" + encodeSegment(handle) + "/reputation", Map.of(),
                Directory.Reputation::from);
    }

    /** {@code GET /clans} — the clan directory, optionally filtered by name or tag. */
    public CompletableFuture<ApiResult<Page<Clan>>> clans(Credential credential, String cursor,
                                                          int limit, String search) {
        Map<String, String> query = pageQuery(cursor, limit);
        if (search != null && !search.isBlank()) {
            query.put("q", search.trim());
        }
        return get(credential, null, "/clans", query, pageOf(Clan::from));
    }

    /** {@code GET /clans/{id}} — by id or slug. Public profile only, with no roster. */
    public CompletableFuture<ApiResult<Clan>> clanById(Credential credential, String idOrSlug) {
        return get(credential, null, "/clans/" + encodeSegment(idOrSlug), Map.of(),
                Clan::fromEnvelope);
    }

    /** {@code GET /servers}. */
    public CompletableFuture<ApiResult<Page<Directory.ServerEntry>>> servers(Credential credential,
                                                                             String cursor, int limit) {
        return get(credential, null, "/servers", pageQuery(cursor, limit),
                pageOf(Directory.ServerEntry::from));
    }

    /** {@code GET /leaderboard} — not paginated; nextCursor is always null. */
    public CompletableFuture<ApiResult<Page<Directory.LeaderboardEntry>>> leaderboard(
            Credential credential, int limit) {
        Map<String, String> query = ApiTransport.query();
        query.put("limit", String.valueOf(Math.clamp(limit, 1, MAX_LEADERBOARD_SIZE)));
        return get(credential, null, "/leaderboard", query, pageOf(Directory.LeaderboardEntry::from));
    }

    /**
     * {@code GET /search} — players and clans.
     *
     * <p>The one list endpoint that returns two named arrays rather than
     * {@code items}/{@code nextCursor}, so its result is not a {@link Page}.
     */
    public CompletableFuture<ApiResult<Directory.SearchResults>> search(Credential credential,
                                                                        String queryText, String type) {
        Map<String, String> query = ApiTransport.query();
        query.put("q", queryText);
        if (type != null && !type.isBlank()) {
            query.put("type", type);
        }
        return get(credential, null, "/search", query, Directory.SearchResults::from);
    }

    /** {@code GET /tags/{tag}} — posts carrying a tag, without the leading hash. */
    public CompletableFuture<ApiResult<Page<Post>>> postsByTag(Credential credential, String tag,
                                                               String cursor, int limit) {
        String cleaned = tag.startsWith("#") ? tag.substring(1) : tag;
        return get(credential, null, "/tags/" + encodeSegment(cleaned), pageQuery(cursor, limit),
                pageOf(Post::from));
    }

    /** {@code GET /posts/{id}} — scope {@link Scope#POSTS_READ}. */
    public CompletableFuture<ApiResult<Post>> post(Credential credential, String id) {
        return get(credential, null, "/posts/" + encodeSegment(id), Map.of(), Post::fromEnvelope);
    }

    /** {@code GET /posts/{id}/comments} — top level comments, oldest first. */
    public CompletableFuture<ApiResult<Page<Social.Comment>>> postComments(Credential credential,
                                                                           String id, String cursor,
                                                                           int limit) {
        return get(credential, null, "/posts/" + encodeSegment(id) + "/comments",
                pageQuery(cursor, limit), pageOf(Social.Comment::from));
    }

    /**
     * {@code GET /comments/{id}/replies} — scope {@link Scope#POSTS_READ}. Oldest first.
     *
     * <p>Everything hanging under one top level comment, flattened the way the site draws it.
     * Each row still carries its own {@code parentId}, so the real shape of the conversation
     * is recoverable even though the list is not nested.
     *
     * <p>Ask this of a top level comment only. A reply has no chain of its own, and the API
     * answers 400 rather than an empty list, on the grounds that an empty list would read as a
     * conversation that stopped. {@link Social.Comment#hasReplies()} is the check to make
     * first.
     */
    public CompletableFuture<ApiResult<Page<Social.Comment>>> commentReplies(Credential credential,
                                                                             String commentId,
                                                                             String cursor,
                                                                             int limit) {
        return get(credential, null, "/comments/" + encodeSegment(commentId) + "/replies",
                pageQuery(cursor, limit), pageOf(Social.Comment::from));
    }

    /** As {@link #createComment(Credential, String, String, String, String)}, with no image. */
    public CompletableFuture<ApiResult<Social.Comment>> createComment(Credential credential,
                                                                      String postId, String content,
                                                                      String parentId) {
        return createComment(credential, postId, content, parentId, null);
    }

    /**
     * {@code POST /posts/{id}/comments} — scope {@link Scope#ME_COMMENTS_WRITE}. Returns 201.
     *
     * <p>Commenting and replying are the same call: pass {@code parentId} to answer another
     * comment rather than the post. The comment answered has to belong to the same post, which
     * the server checks and refuses rather than silently re-parenting.
     *
     * <p>Like posting, this is the same act as typing it in a browser — the person answered is
     * notified, @mentions are notified, and it counts against the same thirty comments an hour
     * the website counts against. A second token does not buy a second allowance.
     *
     * @param parentId the comment being answered, or null to comment on the post
     * @param imageUrl a path from {@link #uploadImage}, or a link to an image hosted elsewhere
     */
    public CompletableFuture<ApiResult<Social.Comment>> createComment(Credential credential,
                                                                      String postId, String content,
                                                                      String parentId,
                                                                      String imageUrl) {
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.isEmpty()) {
            return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                    "A comment needs some text.", transport.lastRateLimit()));
        }
        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                    "A comment is at most " + MAX_COMMENT_LENGTH + " characters. That one is "
                            + trimmed.length() + ".", transport.lastRateLimit()));
        }
        if (postId == null || postId.isBlank()) {
            return completed(ApiResult.failure(ApiErrorKind.BAD_REQUEST, 400,
                    "A comment needs a post to go under.", transport.lastRateLimit()));
        }
        JsonObject body = new JsonObject();
        body.addProperty("content", trimmed);
        if (parentId != null && !parentId.isBlank()) {
            body.addProperty("parentId", parentId);
        }
        if (imageUrl != null && !imageUrl.isBlank()) {
            body.addProperty("imageUrl", imageUrl);
        }
        return post(credential, TokenKind.PERSONAL,
                "/posts/" + encodeSegment(postId) + "/comments", body,
                Social.Comment::fromEnvelope);
    }

    // ---------------------------------------------------------------------- plumbing

    private <T> CompletableFuture<ApiResult<T>> get(Credential credential, TokenKind required,
                                                    String path, Map<String, String> query,
                                                    Function<JsonObject, T> mapper) {
        ApiResult<T> mismatch = checkKind(credential, required);
        if (mismatch != null) {
            return completed(mismatch);
        }
        return transport.get(credential, path, query).thenApply(result -> mapResult(result, mapper));
    }

    private <T> CompletableFuture<ApiResult<T>> post(Credential credential, TokenKind required,
                                                     String path, JsonObject body,
                                                     Function<JsonObject, T> mapper) {
        ApiResult<T> mismatch = checkKind(credential, required);
        if (mismatch != null) {
            return completed(mismatch);
        }
        return transport.post(credential, path, body.toString())
                .thenApply(result -> mapResult(result, mapper));
    }

    private <T> CompletableFuture<ApiResult<T>> patch(Credential credential, TokenKind required,
                                                      String path, JsonObject body,
                                                      Function<JsonObject, T> mapper) {
        ApiResult<T> mismatch = checkKind(credential, required);
        if (mismatch != null) {
            return completed(mismatch);
        }
        return transport.patch(credential, path, body.toString())
                .thenApply(result -> mapResult(result, mapper));
    }

    /**
     * Applies the mapper, converting a mapping failure into a readable result rather than
     * letting it escape into a future nobody is watching for exceptions.
     */
    private static <T> ApiResult<T> mapResult(ApiResult<JsonObject> result,
                                              Function<JsonObject, T> mapper) {
        if (!result.ok()) {
            return ApiResult.carryFailure(result);
        }
        JsonObject data = ((ApiResult.Success<JsonObject>) result).data();
        try {
            return ApiResult.success(mapper.apply(data), result.rateLimit());
        } catch (RuntimeException e) {
            return ApiResult.failure(ApiErrorKind.MALFORMED_RESPONSE, 200,
                    "AnarchyHub sent a response in an unexpected shape.", result.rateLimit());
        }
    }

    /** Null when the credential is right for the endpoint, a failure to return when it is not. */
    private static <T> ApiResult<T> checkKind(Credential credential, TokenKind required) {
        if (credential == null) {
            return ApiResult.failure(ApiErrorKind.UNAUTHENTICATED, 401,
                    "No token is set up yet.", RateLimitInfo.UNKNOWN);
        }
        if (required == null || credential.kind() == required) {
            return null;
        }
        String needed = required.label().toLowerCase();
        String held = credential.kind().label().toLowerCase();
        return ApiResult.failure(ApiErrorKind.FORBIDDEN, 403,
                "This needs your " + needed + " token, but a " + held + " token is active.",
                RateLimitInfo.UNKNOWN);
    }

    private static <T> CompletableFuture<ApiResult<T>> completed(ApiResult<T> result) {
        return CompletableFuture.completedFuture(result);
    }

    private static Map<String, String> pageQuery(String cursor, int limit) {
        Map<String, String> query = ApiTransport.query();
        query.put("limit", String.valueOf(Math.clamp(limit, 1, MAX_PAGE_SIZE)));
        if (cursor != null && !cursor.isEmpty()) {
            query.put("cursor", cursor);
        }
        return query;
    }

    /** Reads the {@code items}/{@code nextCursor} envelope every list endpoint returns. */
    private static <T> Function<JsonObject, Page<T>> pageOf(Function<JsonObject, T> itemMapper) {
        return data -> new Page<>(Json.mapArray(data, "items", itemMapper),
                Json.string(data, "nextCursor"));
    }

    /**
     * Escapes a value going into the path. Handles and slugs are user-controlled, and one
     * containing a slash would otherwise address a different endpoint entirely.
     */
    private static String encodeSegment(String raw) {
        if (raw == null) {
            return "";
        }
        return java.net.URLEncoder.encode(raw, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
    }
}
