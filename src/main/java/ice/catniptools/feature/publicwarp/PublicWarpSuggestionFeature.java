package ice.catniptools.feature.publicwarp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import ice.catniptools.CatnipToolsClient;
import ice.catniptools.server.CatnipServerState;
import ice.catniptools.server.CatnipServerTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.SharedSuggestionProvider;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Augments {@code /to by <player>} command suggestions with active public warp owners
 * fetched from the Catnip server's {@code /publics} API, including offline owners.
 */
public final class PublicWarpSuggestionFeature {
	private static final long CACHE_TTL_MS = 60_000L;
	private static final long RETRY_COOLDOWN_MS = 15_000L;
	private static final long SERVER_FALLBACK_DELAY_MS = 150L;

	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(HttpClient.Redirect.NORMAL)
			.build();
	private static final Executor FALLBACK_EXECUTOR =
			CompletableFuture.delayedExecutor(SERVER_FALLBACK_DELAY_MS, TimeUnit.MILLISECONDS);

	private static volatile boolean enabled = true;
	private static volatile CacheSnapshot cache = CacheSnapshot.EMPTY;
	private static final Object FETCH_LOCK = new Object();
	private static @Nullable ActiveFetch activeFetch = null;
	private static volatile long lastFailedAtMs = 0L;
	private static volatile String lastError = "";

	private record CacheSnapshot(CatnipServerState target, List<String> names, long fetchedAtMs) {
		private static final CacheSnapshot EMPTY = new CacheSnapshot(CatnipServerState.NONE, List.of(), 0L);
	}

	private record ActiveFetch(CatnipServerState target, CompletableFuture<RefreshResult> future) {
	}

	public record WarpQuery(String fullInput, int argStart, int cursor, String typedPrefix) {
	}

	public record RefreshResult(boolean success, int count, String message) {
	}

	private PublicWarpSuggestionFeature() {
	}

	public static void init() {
		CatnipServerTracker.registerListener(PublicWarpSuggestionFeature::onServerChanged);
	}

	private static void onServerChanged(CatnipServerState state) {
		cache = CacheSnapshot.EMPTY;
		lastFailedAtMs = 0L;
		lastError = "";
		if (enabled && state.publicsApiUrl() != null) {
			refreshAsync(state, true);
		}
	}

	public static boolean isEnabled() {
		return enabled;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
		if (enabled) {
			CatnipServerState current = CatnipServerTracker.getCurrentState();
			if (current.publicsApiUrl() != null && isCacheStale(current)) {
				refreshAsync(current, false);
			}
		}
	}

	public static boolean toggleEnabled() {
		setEnabled(!enabled);
		return enabled;
	}

	public static int getCachedCount() {
		CacheSnapshot snapshot = cache;
		return snapshot.target().equals(CatnipServerTracker.getCurrentState()) ? snapshot.names().size() : 0;
	}

	public static long getLastFetchedAtMs() {
		CacheSnapshot snapshot = cache;
		return snapshot.target().equals(CatnipServerTracker.getCurrentState()) ? snapshot.fetchedAtMs() : 0L;
	}

	public static String getLastError() {
		return lastError;
	}

	/**
	 * Forces an immediate asynchronous refresh of the public warp list for the current server.
	 */
	public static CompletableFuture<RefreshResult> refreshNow() {
		CatnipServerState state = CatnipServerTracker.getCurrentState();
		if (state.publicsApiUrl() == null) {
			return CompletableFuture.completedFuture(new RefreshResult(false, 0, "目前未連線到支援的貓草伺服器"));
		}
		return refreshAsync(state, true);
	}

	private static boolean isCacheStale(CatnipServerState target) {
		CacheSnapshot snapshot = cache;
		if (!snapshot.target().equals(target) || snapshot.fetchedAtMs() <= 0L) {
			return true;
		}
		return (System.currentTimeMillis() - snapshot.fetchedAtMs()) >= CACHE_TTL_MS;
	}

	private static List<String> getCachedNamesFor(CatnipServerState target) {
		CacheSnapshot snapshot = cache;
		return snapshot.target().equals(target) ? snapshot.names() : List.of();
	}

	private static CompletableFuture<RefreshResult> refreshAsync(CatnipServerState target, boolean force) {
		String apiUrl = target.publicsApiUrl();
		if (apiUrl == null) {
			return CompletableFuture.completedFuture(new RefreshResult(false, 0, "不支援的伺服器"));
		}

		long now = System.currentTimeMillis();
		if (!force) {
			if (!isCacheStale(target)) {
				return CompletableFuture.completedFuture(new RefreshResult(true, getCachedNamesFor(target).size(), "快取仍有效"));
			}
			if (lastFailedAtMs > 0L && (now - lastFailedAtMs) < RETRY_COOLDOWN_MS) {
				return CompletableFuture.completedFuture(new RefreshResult(false, 0, lastError));
			}
		}

		ActiveFetch fetch;
		synchronized (FETCH_LOCK) {
			if (activeFetch != null && activeFetch.target().equals(target)) {
				return activeFetch.future();
			}
			fetch = new ActiveFetch(target, new CompletableFuture<>());
			activeFetch = fetch;
		}

		HttpRequest request = HttpRequest.newBuilder()
				.uri(URI.create(apiUrl))
				.timeout(Duration.ofSeconds(8))
				.header("Accept", "application/json")
				.header("User-Agent", "CatnipTools")
				.GET()
				.build();

		try {
			HTTP_CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
					.whenComplete((response, throwable) -> {
						RefreshResult result;
						try {
							if (throwable != null) {
								String message = describeThrowable(throwable);
								recordFailure(target, message);
								result = new RefreshResult(false, 0, message);
							} else if (response.statusCode() < 200 || response.statusCode() >= 300) {
								String message = "HTTP " + response.statusCode();
								recordFailure(target, message);
								result = new RefreshResult(false, 0, message);
							} else {
								List<String> names = parsePublicNames(response.body());
								if (CatnipServerTracker.getCurrentState().equals(target)) {
									cache = new CacheSnapshot(target, names, System.currentTimeMillis());
									lastFailedAtMs = 0L;
									lastError = "";
								}
								result = new RefreshResult(true, names.size(), "已更新 " + names.size() + " 個公傳點");
							}
						} catch (Exception e) {
							String message = describeThrowable(e);
							recordFailure(target, message);
							result = new RefreshResult(false, 0, message);
						} finally {
							synchronized (FETCH_LOCK) {
								if (activeFetch == fetch) {
									activeFetch = null;
								}
							}
						}
						fetch.future().complete(result);
					});
		} catch (Exception e) {
			synchronized (FETCH_LOCK) {
				if (activeFetch == fetch) {
					activeFetch = null;
				}
			}
			String message = describeThrowable(e);
			recordFailure(target, message);
			fetch.future().complete(new RefreshResult(false, 0, message));
		}

		return fetch.future();
	}

	private static void recordFailure(CatnipServerState target, String message) {
		CatnipToolsClient.LOGGER.warn(
				"Failed to fetch public warps for {} ({}): {}",
				target.server().name(),
				target.environmentDisplayName(),
				message
		);
		if (CatnipServerTracker.getCurrentState().equals(target)) {
			lastFailedAtMs = System.currentTimeMillis();
			lastError = message;
		}
	}

	private static String describeThrowable(Throwable throwable) {
		Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
		String msg = cause.getMessage();
		return (msg == null || msg.isBlank()) ? cause.getClass().getSimpleName() : msg;
	}

	/**
	 * Parses the {@code {"publics":[{"name":"..."}]}} JSON payload into an immutable deduplicated list.
	 */
	public static List<String> parsePublicNames(String json) {
		if (json == null || json.isBlank()) {
			return List.of();
		}

		JsonElement root = JsonParser.parseString(json);
		if (!root.isJsonObject()) {
			return List.of();
		}

		JsonObject obj = root.getAsJsonObject();
		JsonElement publicsElement = obj.get("publics");
		if (publicsElement == null || !publicsElement.isJsonArray()) {
			return List.of();
		}

		JsonArray publicsArray = publicsElement.getAsJsonArray();
		List<String> result = new ArrayList<>(publicsArray.size());
		Set<String> seenLower = new HashSet<>();

		for (JsonElement element : publicsArray) {
			if (!element.isJsonObject()) {
				continue;
			}
			JsonElement nameElement = element.getAsJsonObject().get("name");
			if (nameElement == null || !nameElement.isJsonPrimitive()) {
				continue;
			}
			String name = nameElement.getAsString().trim();
			if (name.isEmpty()) {
				continue;
			}
			if (seenLower.add(name.toLowerCase(Locale.ROOT))) {
				result.add(name);
			}
		}

		return List.copyOf(result);
	}

	/**
	 * Parses {@code /to by <prefix>} up to {@code cursor}, returning {@code null} for any other command or extra args.
	 */
	public static @Nullable WarpQuery parsePublicWarpQuery(@Nullable String fullInput, int cursor) {
		if (fullInput == null || cursor <= 0 || cursor > fullInput.length()) {
			return null;
		}

		int pos = fullInput.charAt(0) == '/' ? 1 : 0;
		int firstStart = pos;
		while (pos < cursor && !Character.isWhitespace(fullInput.charAt(pos))) {
			pos++;
		}
		if (!fullInput.regionMatches(true, firstStart, "to", 0, 2) || (pos - firstStart) != 2) {
			return null;
		}

		if (pos >= cursor || !Character.isWhitespace(fullInput.charAt(pos))) {
			return null;
		}
		while (pos < cursor && Character.isWhitespace(fullInput.charAt(pos))) {
			pos++;
		}

		int secondStart = pos;
		while (pos < cursor && !Character.isWhitespace(fullInput.charAt(pos))) {
			pos++;
		}
		if (!fullInput.regionMatches(true, secondStart, "by", 0, 2) || (pos - secondStart) != 2) {
			return null;
		}

		if (pos >= cursor || !Character.isWhitespace(fullInput.charAt(pos))) {
			return null;
		}
		while (pos < cursor && Character.isWhitespace(fullInput.charAt(pos))) {
			pos++;
		}

		int argStart = pos;
		for (int i = argStart; i < cursor; i++) {
			if (Character.isWhitespace(fullInput.charAt(i))) {
				return null;
			}
		}

		return new WarpQuery(fullInput, argStart, cursor, fullInput.substring(argStart, cursor));
	}

	/**
	 * Merges server-provided suggestions with cached public warp owner names matching the typed prefix.
	 */
	public static Suggestions mergeSuggestions(
			WarpQuery query,
			@Nullable Suggestions serverSuggestions,
			List<String> publicNames) {
		StringRange argRange = StringRange.between(query.argStart(), query.cursor());
		List<Suggestion> combined = new ArrayList<>();
		Set<String> seenLower = new HashSet<>();

		if (serverSuggestions != null && !serverSuggestions.isEmpty()) {
			for (Suggestion suggestion : serverSuggestions.getList()) {
				combined.add(suggestion);
				seenLower.add(suggestion.getText().toLowerCase(Locale.ROOT));
			}
		}

		String prefixLower = query.typedPrefix().toLowerCase(Locale.ROOT);
		for (String name : publicNames) {
			if (name == null || name.isBlank()) {
				continue;
			}
			String nameLower = name.toLowerCase(Locale.ROOT);
			if (seenLower.contains(nameLower)) {
				continue;
			}
			if (SharedSuggestionProvider.matchesSubStr(prefixLower, nameLower)) {
				combined.add(new Suggestion(argRange, name));
				seenLower.add(nameLower);
			}
		}

		if (combined.isEmpty()) {
			return serverSuggestions != null ? serverSuggestions : Suggestions.empty().join();
		}

		return Suggestions.create(query.fullInput(), combined);
	}

	/**
	 * Wraps {@code baseFuture} to merge public warp owner suggestions when typing {@code /to by <player>}.
	 */
	public static CompletableFuture<Suggestions> augmentSuggestions(
			String fullInput,
			int cursor,
			CompletableFuture<Suggestions> baseFuture,
			Predicate<CompletableFuture<Suggestions>> isStillActive) {
		if (!enabled || !CatnipServerTracker.isOnCatnipNetwork()) {
			return baseFuture;
		}

		WarpQuery query = parsePublicWarpQuery(fullInput, cursor);
		if (query == null) {
			return baseFuture;
		}

		CatnipServerState state = CatnipServerTracker.getCurrentState();
		refreshAsync(state, false);

		if (baseFuture.isDone()) {
			if (baseFuture.isCancelled() || baseFuture.isCompletedExceptionally()) {
				return baseFuture;
			}
			return CompletableFuture.completedFuture(
					mergeSuggestions(query, baseFuture.join(), getCachedNamesFor(state))
			);
		}

		CompletableFuture<Suggestions> mergedFuture = new CompletableFuture<>();
		baseFuture.whenComplete((serverSuggestions, throwable) -> {
			if (throwable != null) {
				if (baseFuture.isCancelled()) {
					mergedFuture.cancel(false);
				} else {
					mergedFuture.completeExceptionally(throwable);
				}
			} else {
				mergedFuture.complete(mergeSuggestions(query, serverSuggestions, getCachedNamesFor(state)));
			}
		});

		// Fallback in case the server/proxy drops or delays empty suggestion packets for offline prefixes.
		FALLBACK_EXECUTOR.execute(() -> {
			if (mergedFuture.isDone() || baseFuture.isDone()) {
				return;
			}
			Minecraft.getInstance().execute(() -> {
				if (mergedFuture.isDone() || baseFuture.isDone() || !isStillActive.test(mergedFuture)) {
					return;
				}
				List<String> names = getCachedNamesFor(state);
				if (!names.isEmpty()) {
					mergedFuture.complete(mergeSuggestions(query, null, names));
				}
			});
		});

		return mergedFuture;
	}
}
