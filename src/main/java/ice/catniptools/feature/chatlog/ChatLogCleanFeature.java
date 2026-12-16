package ice.catniptools.feature.chatlog;

import ice.catniptools.CatnipToolsClient;
import ice.catniptools.server.CatnipServerTracker;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cleans Catnip server chat log messages by stripping custom-font prefixes/avatars,
 * preserving readable channel prefixes, appending real IDs for nicknamed players,
 * and collapsing multi-line pixel-art image previews into {@code [圖片]} placeholders.
 */
public final class ChatLogCleanFeature {
	private static final Identifier DEFAULT_FONT_ID = Identifier.withDefaultNamespace("default");
	private static final Identifier UNIFORM_FONT_ID = Identifier.withDefaultNamespace("uniform");
	private static final Pattern LEGACY_FORMATTING_PATTERN = Pattern.compile("(?i)§[0-9a-fk-orx]");
	private static final Pattern LEADING_TIMESTAMP_PATTERN = Pattern.compile("^(?:\\[\\d{1,2}:\\d{2}(?::\\d{2})?\\]\\s*)+");
	private static final Pattern PRE_SENDER_PATTERN = Pattern.compile("^\\s*(?:\\[\\d{1,2}:\\d{2}(?::\\d{2})?\\]\\s*)*$");
	private static final Pattern HOVER_REAL_ID_PATTERN = Pattern.compile("^\\(([A-Za-z0-9_.]{1,32})\\)$");
	private static final Pattern LEGEND_RHS_PATTERN = Pattern.compile("^\\s*=\\s*([^|\\r\\n]+)");
	private static final Pattern HOVER_LEGEND_LINE_PATTERN = Pattern.compile("^\\s*([^\\s=]+)\\s*=\\s*([^|\\r\\n]+)");
	private static final int IMAGE_GLYPH_MIN_CHARS = 16;
	private static final int MAX_SENDER_LENGTH = 64;
	private static final int DEBUG_TEXT_MAX_CODE_POINTS = 24;
	private static final int DEBUG_HOVER_MAX_CODE_POINTS = 80;

	private static final Map<String, String> LEARNED_CHANNEL_ICONS = new ConcurrentHashMap<>();
	private static volatile boolean enabled = true;
	private static volatile boolean debugEnabled = false;

	private record Token(
			boolean glyph,
			String text,
			int glyphChars,
			@Nullable String openUrl,
			@Nullable String hoverText,
			@Nullable String suggestCommand
	) {
	}

	private static final class DebugRun {
		private final String font;
		private final @Nullable String click;
		private final @Nullable String hover;
		private final StringBuilder text;
		private int mergedCount = 1;

		private DebugRun(String font, @Nullable String click, @Nullable String hover, String text) {
			this.font = font;
			this.click = click;
			this.hover = hover;
			this.text = new StringBuilder(text);
		}
	}

	private ChatLogCleanFeature() {
	}

	public static void init() {
		CatnipServerTracker.registerListener(state -> clearLearnedChannelIcons());
	}

	public static void clearLearnedChannelIcons() {
		LEARNED_CHANNEL_ICONS.clear();
	}

	public static boolean isEnabled() {
		return enabled;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
	}

	public static boolean toggleEnabled() {
		enabled = !enabled;
		return enabled;
	}

	public static boolean isDebugEnabled() {
		return debugEnabled;
	}

	public static void setDebugEnabled(boolean value) {
		debugEnabled = value;
	}

	public static boolean toggleDebugEnabled() {
		debugEnabled = !debugEnabled;
		return debugEnabled;
	}

	public static boolean isActive() {
		return enabled && CatnipServerTracker.isOnCatnipNetwork();
	}

	/**
	 * Formats a chat component for log output when active, or returns {@code null} to keep vanilla formatting.
	 */
	public static @Nullable String formatForLog(@Nullable Component content) {
		if (content == null) {
			return null;
		}
		return formatComponent(content);
	}

	/**
	 * Logs the raw component tree summary when debug logging is enabled.
	 */
	public static void logDebugIfEnabled(@Nullable Component content, @Nullable String cleaned) {
		if (!debugEnabled || content == null) {
			return;
		}
		String plain = stripLegacy(content.getString()).stripLeading();
		String withoutTimestamp = LEADING_TIMESTAMP_PATTERN.matcher(plain).replaceFirst("");
		if (withoutTimestamp.startsWith("[CatnipTools] ")) {
			return;
		}
		CatnipToolsClient.LOGGER.info(
				"[CTools/LogDebug] {} | cleaned={}",
				formatDebugSummary(content),
				cleaned != null ? cleaned : "<unchanged>"
		);
	}

	/**
	 * Formats a compact, codepoint-escaped summary of a {@link Component} tree for debugging,
	 * coalescing consecutive segments that share identical {@code (font, click, hover)} metadata.
	 */
	public static String formatDebugSummary(Component content) {
		List<DebugRun> runs = new ArrayList<>();
		content.visit((style, text) -> {
			if (text.isEmpty()) {
				return Optional.empty();
			}
			String font = formatFont(style.getFont());
			String click = formatClick(style.getClickEvent());
			String hover = style.getHoverEvent() instanceof HoverEvent.ShowText(Component value)
					? value.getString()
					: null;

			if (!runs.isEmpty()) {
				DebugRun last = runs.getLast();
				if (Objects.equals(last.font, font)
						&& Objects.equals(last.click, click)
						&& Objects.equals(last.hover, hover)) {
					last.text.append(text);
					last.mergedCount++;
					return Optional.empty();
				}
			}

			runs.add(new DebugRun(font, click, hover, text));
			return Optional.empty();
		}, Style.EMPTY);

		StringBuilder sb = new StringBuilder();
		for (DebugRun run : runs) {
			if (!sb.isEmpty()) {
				sb.append(", ");
			}
			sb.append("{font=").append(run.font);
			if (run.mergedCount > 1) {
				sb.append(", segs=").append(run.mergedCount);
			}
			sb.append(", text=\"").append(escapeForDebug(run.text.toString(), DEBUG_TEXT_MAX_CODE_POINTS)).append('"');
			if (run.click != null) {
				sb.append(", click=").append(run.click);
			}
			if (run.hover != null) {
				sb.append(", hover=\"").append(escapeForDebug(run.hover, DEBUG_HOVER_MAX_CODE_POINTS)).append('"');
			}
			sb.append('}');
		}
		return sb.toString();
	}

	/**
	 * Parses and cleans a {@link Component} regardless of connection state.
	 * Returns {@code null} when the component is neither a recognized player chat message nor contains an image preview.
	 */
	public static @Nullable String formatComponent(Component content) {
		List<Token> tokens = tokenize(content);
		if (tokens.isEmpty()) {
			return null;
		}

		learnChannelIcons(tokens);

		String formattedChat = tryFormatPlayerChat(tokens);
		if (formattedChat != null) {
			return formattedChat;
		}

		return formatStandaloneIfNeeded(tokens);
	}

	private static List<Token> tokenize(Component content) {
		List<Token> tokens = new ArrayList<>();
		content.visit((style, text) -> {
			if (text != null && !text.isEmpty()) {
				String openUrl = style.getClickEvent() instanceof ClickEvent.OpenUrl(URI uri)
						? uri.toString()
						: null;
				String suggestCommand = style.getClickEvent() instanceof ClickEvent.SuggestCommand(String command)
						? command
						: null;
				String hoverText = style.getHoverEvent() instanceof HoverEvent.ShowText(Component value)
						? stripLegacy(value.getString())
						: null;

				if (isCustomFont(style.getFont())) {
					int nonWsCount = countNonWhitespaceCodePoints(text);
					tokens.add(new Token(true, text, nonWsCount, openUrl, hoverText, suggestCommand));
				} else {
					splitDefaultFontText(text, openUrl, hoverText, suggestCommand, tokens);
				}
			}
			return Optional.empty();
		}, Style.EMPTY);
		return tokens;
	}

	private static boolean isCustomFont(@Nullable FontDescription font) {
		if (font == null || FontDescription.DEFAULT.equals(font)) {
			return false;
		}
		if (font instanceof FontDescription.Resource resource) {
			Identifier id = resource.id();
			return !DEFAULT_FONT_ID.equals(id) && !UNIFORM_FONT_ID.equals(id);
		}
		return true;
	}

	private static void splitDefaultFontText(
			String text,
			@Nullable String openUrl,
			@Nullable String hoverText,
			@Nullable String suggestCommand,
			List<Token> out
	) {
		int len = text.length();
		int normalStart = 0;
		int i = 0;

		while (i < len) {
			int cp = text.codePointAt(i);
			int charCount = Character.charCount(cp);

			if (isSpecialGlyphCodePoint(cp)) {
				if (i > normalStart) {
					out.add(new Token(false, text.substring(normalStart, i), 0, openUrl, hoverText, suggestCommand));
				}
				int end = i + charCount;
				while (end < len) {
					int nextCp = text.codePointAt(end);
					if (!isSpecialGlyphCodePoint(nextCp)) {
						break;
					}
					end += Character.charCount(nextCp);
				}
				String glyphRun = text.substring(i, end);
				out.add(new Token(true, glyphRun, glyphRun.codePointCount(0, glyphRun.length()), openUrl, hoverText, suggestCommand));
				i = end;
				normalStart = end;
			} else if (isPixelFontChar(cp)) {
				int end = i + charCount;
				int runChars = 1;
				while (end < len) {
					int nextCp = text.codePointAt(end);
					if (!isPixelFontChar(nextCp)) {
						break;
					}
					end += Character.charCount(nextCp);
					runChars++;
				}
				if (runChars >= IMAGE_GLYPH_MIN_CHARS) {
					if (i > normalStart) {
						out.add(new Token(false, text.substring(normalStart, i), 0, openUrl, hoverText, suggestCommand));
					}
					out.add(new Token(true, text.substring(i, end), runChars, openUrl, hoverText, suggestCommand));
					normalStart = end;
				}
				i = end;
			} else {
				i += charCount;
			}
		}

		if (normalStart < len) {
			out.add(new Token(false, text.substring(normalStart), 0, openUrl, hoverText, suggestCommand));
		}
	}

	private static boolean isSpecialGlyphCodePoint(int cp) {
		return cp == 0xFFFC
				|| (cp >= 0xE000 && cp <= 0xF8FF)
				|| (cp >= 0xF0000 && cp <= 0xFFFFD)
				|| (cp >= 0x100000 && cp <= 0x10FFFD);
	}

	private static boolean isPixelFontChar(int cp) {
		return cp >= 0x0110 && cp <= 0x013F;
	}

	private static int countNonWhitespaceCodePoints(String text) {
		int count = 0;
		for (int i = 0; i < text.length(); ) {
			int cp = text.codePointAt(i);
			if (!Character.isWhitespace(cp)) {
				count++;
			}
			i += Character.charCount(cp);
		}
		return count;
	}

	private static @Nullable String tryFormatPlayerChat(List<Token> tokens) {
		int ltTokenIdx = -1;
		int ltCharIdx = -1;
		StringBuilder preBuilder = new StringBuilder();

		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			if (token.glyph()) {
				continue;
			}
			int idx = token.text().indexOf('<');
			if (idx >= 0) {
				preBuilder.append(token.text(), 0, idx);
				ltTokenIdx = i;
				ltCharIdx = idx;
				break;
			}
			preBuilder.append(token.text());
		}

		if (ltTokenIdx < 0) {
			return null;
		}

		String strippedPre = stripLegacy(preBuilder.toString());
		if (!PRE_SENDER_PATTERN.matcher(strippedPre).matches()) {
			return null;
		}

		String channelPrefix = detectChannelPrefix(tokens, ltTokenIdx);

		int gtTokenIdx = -1;
		int gtCharIdx = -1;
		StringBuilder senderBuilder = new StringBuilder();

		String ltText = tokens.get(ltTokenIdx).text();
		int sameTokenGt = ltText.indexOf('>', ltCharIdx + 1);
		if (sameTokenGt >= 0) {
			senderBuilder.append(ltText, ltCharIdx + 1, sameTokenGt);
			gtTokenIdx = ltTokenIdx;
			gtCharIdx = sameTokenGt;
		} else {
			senderBuilder.append(ltText, ltCharIdx + 1, ltText.length());
			for (int i = ltTokenIdx + 1; i < tokens.size(); i++) {
				Token token = tokens.get(i);
				if (token.glyph()) {
					continue;
				}
				int idx = token.text().indexOf('>');
				if (idx >= 0) {
					senderBuilder.append(token.text(), 0, idx);
					gtTokenIdx = i;
					gtCharIdx = idx;
					break;
				}
				senderBuilder.append(token.text());
			}
		}

		if (gtTokenIdx < 0) {
			return null;
		}

		String sender = stripLegacy(senderBuilder.toString()).trim();
		if (sender.isEmpty()
				|| sender.length() > MAX_SENDER_LENGTH
				|| sender.indexOf('<') >= 0
				|| sender.indexOf('>') >= 0
				|| sender.indexOf('\r') >= 0
				|| sender.indexOf('\n') >= 0) {
			return null;
		}

		String realId = detectSenderRealId(tokens, ltTokenIdx, gtTokenIdx);
		if (realId != null
				&& !sender.equalsIgnoreCase(realId)
				&& !sender.toLowerCase(Locale.ROOT).contains("(" + realId.toLowerCase(Locale.ROOT) + ")")) {
			sender = sender + "(" + realId + ")";
		}

		List<Token> bodyTokens = new ArrayList<>();
		Token gtToken = tokens.get(gtTokenIdx);
		if (gtCharIdx + 1 < gtToken.text().length()) {
			bodyTokens.add(new Token(
					false,
					gtToken.text().substring(gtCharIdx + 1),
					0,
					gtToken.openUrl(),
					gtToken.hoverText(),
					gtToken.suggestCommand()
			));
		}
		for (int i = gtTokenIdx + 1; i < tokens.size(); i++) {
			bodyTokens.add(tokens.get(i));
		}

		String prefix = channelPrefix != null ? channelPrefix + " " : "";
		String body = formatBody(bodyTokens, true);
		return body.isEmpty() ? prefix + "<" + sender + ">" : prefix + "<" + sender + "> " + body;
	}

	private static @Nullable String detectSenderRealId(List<Token> tokens, int ltTokenIdx, int gtTokenIdx) {
		for (int i = ltTokenIdx; i <= gtTokenIdx; i++) {
			String realId = extractRealIdFromHover(tokens.get(i).hoverText());
			if (realId != null) {
				return realId;
			}
		}
		return null;
	}

	private static @Nullable String extractRealIdFromHover(@Nullable String hoverText) {
		if (hoverText == null || hoverText.isBlank()) {
			return null;
		}
		int start = 0;
		int len = hoverText.length();
		while (start < len) {
			int nl = hoverText.indexOf('\n', start);
			int end = nl >= 0 ? nl : len;
			String line = hoverText.substring(start, end).trim();
			if (!line.isEmpty()) {
				Matcher matcher = HOVER_REAL_ID_PATTERN.matcher(line);
				return matcher.matches() ? matcher.group(1) : null;
			}
			start = end + 1;
		}
		return null;
	}

	private static void learnChannelIcons(List<Token> tokens) {
		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			if (!token.glyph()) {
				continue;
			}

			String hoverText = token.hoverText();
			if (hoverText != null && !hoverText.isBlank()) {
				learnFromHoverLegend(hoverText);
			}

			if (token.glyphChars() == 1) {
				String symbol = token.text().trim();
				if (!symbol.isEmpty()) {
					StringBuilder rhs = new StringBuilder();
					for (int j = i + 1; j < tokens.size(); j++) {
						Token next = tokens.get(j);
						if (next.glyph()) {
							break;
						}
						rhs.append(stripLegacy(next.text()));
					}
					Matcher matcher = LEGEND_RHS_PATTERN.matcher(rhs.toString());
					if (matcher.find()) {
						String prefix = matchChannelName(matcher.group(1));
						if (prefix != null) {
							LEARNED_CHANNEL_ICONS.put(symbol, prefix);
						}
					}
				}
			}
		}
	}

	private static void learnFromHoverLegend(String hoverText) {
		int start = 0;
		int len = hoverText.length();
		while (start < len) {
			int nl = hoverText.indexOf('\n', start);
			int end = nl >= 0 ? nl : len;
			String line = hoverText.substring(start, end);
			Matcher matcher = HOVER_LEGEND_LINE_PATTERN.matcher(line);
			if (matcher.find()) {
				String symbol = matcher.group(1);
				if (symbol.codePointCount(0, symbol.length()) == 1) {
					String prefix = matchChannelName(matcher.group(2));
					if (prefix != null) {
						LEARNED_CHANNEL_ICONS.put(symbol, prefix);
					}
				}
			}
			start = end + 1;
		}
	}

	private static @Nullable String matchChannelName(String channelName) {
		String trimmed = channelName.trim();
		String lower = trimmed.toLowerCase(Locale.ROOT);
		if (trimmed.contains("區域頻道")) {
			return "[^]";
		}
		if (trimmed.contains("房間頻道")) {
			return "[!]";
		}
		if (trimmed.contains("公共頻道")) {
			return "[@]";
		}
		if (trimmed.contains("語音") || lower.contains("discord")) {
			return "[#]";
		}
		if (trimmed.contains("廣告頻道")) {
			return "[$]";
		}
		if (trimmed.contains("私人頻道") || trimmed.contains("私訊") || trimmed.contains("密語")) {
			return "[M]";
		}
		return null;
	}

	private static @Nullable String detectChannelPrefix(List<Token> tokens, int ltTokenIdx) {
		for (int i = 0; i < ltTokenIdx; i++) {
			Token token = tokens.get(i);
			if (!token.glyph()) {
				continue;
			}
			String learned = LEARNED_CHANNEL_ICONS.get(token.text().trim());
			if (learned != null) {
				return learned;
			}
		}
		for (int i = 0; i < ltTokenIdx; i++) {
			Token token = tokens.get(i);
			if (!token.glyph()) {
				continue;
			}
			String byCodePoint = matchChannelCodePoint(token.text());
			if (byCodePoint != null) {
				return byCodePoint;
			}
		}
		for (int i = 0; i < ltTokenIdx; i++) {
			Token token = tokens.get(i);
			if (!token.glyph()) {
				continue;
			}
			String byCommand = matchChannelSuggestCommand(token.suggestCommand());
			if (byCommand != null) {
				return byCommand;
			}
		}
		return null;
	}

	private static @Nullable String matchChannelCodePoint(String text) {
		return switch (text.trim()) {
			case "\u0087", "\u008D" -> "[^]";
			case "\u0088" -> "[!]";
			case "\u0084", "\u008A" -> "[@]";
			case "\u0085", "\u008B" -> "[#]";
			case "\u0137" -> "[$]";
			case "\u0086", "\u008C" -> "[M]";
			default -> null;
		};
	}

	private static @Nullable String matchChannelSuggestCommand(@Nullable String suggestCommand) {
		if (suggestCommand == null) {
			return null;
		}
		String cmd = suggestCommand.trim();
		String cmdLower = cmd.toLowerCase(Locale.ROOT);
		if (cmd.startsWith("^")) {
			return "[^]";
		}
		if (cmd.startsWith("!")) {
			return "[!]";
		}
		if (cmd.startsWith("@")) {
			return "[@]";
		}
		if (cmd.startsWith("#")) {
			return "[#]";
		}
		if (cmd.startsWith("$")) {
			return "[$]";
		}
		if (cmdLower.startsWith("/msg") || cmdLower.startsWith("/tell") || cmdLower.startsWith("/w ")) {
			return "[M]";
		}
		return null;
	}

	private static @Nullable String formatStandaloneIfNeeded(List<Token> tokens) {
		if (!containsImagePreviewGroup(tokens)) {
			return null;
		}
		return formatBody(tokens, false);
	}

	private static boolean containsImagePreviewGroup(List<Token> tokens) {
		for (int i = 0; i < tokens.size(); i++) {
			if (!tokens.get(i).glyph()) {
				continue;
			}
			GlyphGroup group = scanGlyphGroup(tokens, i);
			if (group.isImage()) {
				return true;
			}
			i = group.lastGlyphIdx();
		}
		return false;
	}

	private static String formatBody(List<Token> bodyTokens, boolean stripLeadingWhitespace) {
		StringBuilder plainTextBuilder = new StringBuilder();
		for (Token token : bodyTokens) {
			if (!token.glyph()) {
				plainTextBuilder.append(stripLegacy(token.text()));
			}
		}
		String plainBodyText = plainTextBuilder.toString();

		StringBuilder sb = new StringBuilder();
		boolean pendingSpaceAfterImage = false;

		for (int i = 0; i < bodyTokens.size(); i++) {
			Token token = bodyTokens.get(i);
			if (!token.glyph()) {
				String cleaned = stripLegacy(token.text());
				if (pendingSpaceAfterImage) {
					if (cleaned.isBlank()) {
						continue;
					}
					cleaned = cleaned.stripLeading();
					if (!sb.isEmpty() && !Character.isWhitespace(sb.charAt(sb.length() - 1))) {
						sb.append(' ');
					}
					pendingSpaceAfterImage = false;
				} else if (sb.isEmpty() && stripLeadingWhitespace) {
					cleaned = cleaned.stripLeading();
				}

				if (!cleaned.isEmpty()) {
					sb.append(cleaned);
				}
				continue;
			}

			GlyphGroup group = scanGlyphGroup(bodyTokens, i);
			i = group.lastGlyphIdx();

			if (!group.isImage()) {
				continue;
			}

			String placeholder = (group.firstOpenUrl() != null && !plainBodyText.contains(group.firstOpenUrl()))
					? "[圖片: " + group.firstOpenUrl() + "]"
					: "[圖片]";

			if (!sb.isEmpty()) {
				trimTrailingWhitespaceInPlace(sb);
				if (!sb.isEmpty()) {
					sb.append(' ');
				}
			}
			sb.append(placeholder);
			pendingSpaceAfterImage = true;
		}

		return sb.toString().stripTrailing();
	}

	private record GlyphGroup(int lastGlyphIdx, int totalGlyphChars, @Nullable String firstOpenUrl) {
		private boolean isImage() {
			return totalGlyphChars >= IMAGE_GLYPH_MIN_CHARS;
		}
	}

	private static GlyphGroup scanGlyphGroup(List<Token> tokens, int startIdx) {
		int totalGlyphChars = 0;
		String firstOpenUrl = null;
		int lastGlyphIdx = startIdx;

		for (int k = startIdx; k < tokens.size(); k++) {
			Token token = tokens.get(k);
			if (token.glyph()) {
				totalGlyphChars += token.glyphChars();
				if (firstOpenUrl == null && token.openUrl() != null) {
					firstOpenUrl = token.openUrl();
				}
				lastGlyphIdx = k;
			} else if (!stripLegacy(token.text()).isBlank()) {
				break;
			}
		}

		return new GlyphGroup(lastGlyphIdx, totalGlyphChars, firstOpenUrl);
	}

	private static String formatFont(@Nullable FontDescription font) {
		if (font == null) {
			return "default";
		}
		if (font instanceof FontDescription.Resource resource) {
			return resource.id().toString();
		}
		return font.toString();
	}

	private static @Nullable String formatClick(@Nullable ClickEvent click) {
		if (click == null) {
			return null;
		}
		return switch (click) {
			case ClickEvent.OpenUrl(URI uri) -> "open_url:" + uri;
			case ClickEvent.SuggestCommand(String command) -> "suggest:" + command;
			case ClickEvent.RunCommand(String command) -> "run:" + command;
			default -> click.action().toString();
		};
	}

	private static String escapeForDebug(String text, int maxCodePoints) {
		int totalCodePoints = text.codePointCount(0, text.length());
		StringBuilder sb = new StringBuilder();
		int emitted = 0;

		for (int i = 0; i < text.length() && emitted < maxCodePoints; ) {
			int cp = text.codePointAt(i);
			i += Character.charCount(cp);
			emitted++;

			if (cp == '\n') {
				sb.append("\\n");
			} else if (cp == '\r') {
				sb.append("\\r");
			} else if (cp == '\t') {
				sb.append("\\t");
			} else if (cp == '"') {
				sb.append("\\\"");
			} else if (cp == '\\') {
				sb.append("\\\\");
			} else if ((cp >= 0x20 && cp <= 0x7E)
					|| (cp >= 0x3000 && cp <= 0x9FFF)
					|| (cp >= 0xFF00 && cp <= 0xFFEF)) {
				sb.appendCodePoint(cp);
			} else if (cp <= 0xFFFF) {
				sb.append(String.format(Locale.ROOT, "\\u%04X", cp));
			} else {
				sb.append(String.format(Locale.ROOT, "\\U%08X", cp));
			}
		}

		if (totalCodePoints > maxCodePoints) {
			sb.append("...(len=").append(totalCodePoints).append(')');
		}
		return sb.toString();
	}

	private static String stripLegacy(String text) {
		return LEGACY_FORMATTING_PATTERN.matcher(text).replaceAll("");
	}

	private static void trimTrailingWhitespaceInPlace(StringBuilder sb) {
		int end = sb.length();
		while (end > 0) {
			int cp = sb.codePointBefore(end);
			if (!Character.isWhitespace(cp)) {
				break;
			}
			end -= Character.charCount(cp);
		}
		sb.setLength(end);
	}
}
