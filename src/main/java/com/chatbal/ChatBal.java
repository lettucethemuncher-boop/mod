package com.chatbal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.HoverEvent;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ChatBal implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("chat-bal");

	private static final long KEEP_BALANCE_MS = 10 * 60_000L;
	private static final long AUTO_GAP_MS = 10_000L;
	private static final long REPLY_WAIT_MS = 5_000L;
	private static final int MAX_QUEUE = 5;

	private record Cached(String amount, long time) {}

	private record Segment(Style style, String text) {}

	private final Map<String, Cached> balances = new HashMap<>();
	private final ArrayDeque<String> queue = new ArrayDeque<>();

	private boolean auto = false; // off every launch: see README
	private boolean debug = false;
	private String waitingFor = null;
	private long lastSent = 0;

	@Override
	public void onInitializeClient() {
		// Server messages: read /bal replies, and hide the ones auto mode asked for.
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
			if (overlay || !onDonut()) return true;
			return !readBalance(ChatText.strip(message.getString()));
		});

		// Server-formatted chat lines.
		ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
			if (overlay || !onDonut()) return message;
			if (debug) LOGGER.info("[system] {}", message.getString());
			Text tagged = tag(message, null);
			return tagged != null ? tagged : message;
		});

		// Vanilla-style player chat, which cannot be modified in place.
		ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signed, sender, params, time) -> {
			if (!onDonut()) return true;
			if (debug) LOGGER.info("[player] {}", message.getString());
			Text tagged = tag(message, sender == null ? null : sender.name());
			if (tagged == null) return true;
			MinecraftClient.getInstance().inGameHud.getChatHud().addMessage(tagged);
			return false;
		});

		ClientTickEvents.END_CLIENT_TICK.register(this::tick);

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			queue.clear();
			waitingFor = null;
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommandManager.literal("chatbal")
						.then(ClientCommandManager.literal("auto").executes(context -> {
							auto = !auto;
							queue.clear();
							context.getSource().sendFeedback(Text.literal(auto
									? "Chat Bal: auto lookup ON. DonutSMP bans repeated automated commands, so this can get you banned."
									: "Chat Bal: auto lookup OFF."));
							return 1;
						}))
						.then(ClientCommandManager.literal("debug").executes(context -> {
							debug = !debug;
							context.getSource().sendFeedback(Text.literal("Chat Bal: logging chat lines " + (debug ? "ON" : "OFF")));
							return 1;
						}))));
	}

	private static boolean onDonut() {
		ServerInfo server = MinecraftClient.getInstance().getCurrentServerEntry();
		return server != null && server.address.toLowerCase(Locale.ROOT).contains("donutsmp");
	}

	private static boolean isOnline(String name) {
		var network = MinecraftClient.getInstance().getNetworkHandler();
		if (network == null) return false;
		for (PlayerListEntry entry : network.getPlayerList()) {
			if (name.equalsIgnoreCase(entry.getProfile().name())) return true;
		}
		return false;
	}

	/** Stores a /bal reply. Returns true if the line should be hidden. */
	private boolean readBalance(String plain) {
		ChatText.Balance balance = ChatText.parseBalance(plain);
		if (balance == null) return false;

		String name = balance.name() != null
				? balance.name()
				: MinecraftClient.getInstance().getSession().getUsername();
		balances.put(key(name), new Cached(balance.amount(), System.currentTimeMillis()));

		if (waitingFor != null && waitingFor.equals(key(name))) {
			waitingFor = null;
			return true;
		}
		return false;
	}

	/** Returns the line with a balance tag after the sender's name, or null if there is no sender. */
	private Text tag(Text message, String knownSender) {
		List<Segment> segments = new ArrayList<>();
		StringBuilder raw = new StringBuilder();
		message.<Object>visit((style, text) -> {
			segments.add(new Segment(style, text));
			raw.append(text);
			return Optional.empty();
		}, Style.EMPTY);

		ChatText.Name sender = ChatText.findSender(ChatText.strip(raw.toString()),
				name -> knownSender != null ? name.equalsIgnoreCase(knownSender) : isOnline(name));
		if (sender == null) return null;

		int split = ChatText.rawIndex(raw.toString(), sender.end());
		MutableText result = Text.empty();
		int position = 0;
		boolean inserted = false;

		for (Segment segment : segments) {
			int end = position + segment.text().length();
			if (!inserted && split <= end) {
				String before = segment.text().substring(0, split - position);
				String after = segment.text().substring(split - position);
				result.append(Text.literal(before).setStyle(segment.style()));
				result.append(badge(sender.name()));
				result.append(Text.literal(ChatText.activeCodes(before) + after).setStyle(segment.style()));
				inserted = true;
			} else {
				result.append(Text.literal(segment.text()).setStyle(segment.style()));
			}
			position = end;
		}
		return inserted ? result : null;
	}

	private Text badge(String name) {
		Cached cached = balances.get(key(name));
		boolean fresh = cached != null && System.currentTimeMillis() - cached.time() < KEEP_BALANCE_MS;

		if (!fresh && auto && queue.size() < MAX_QUEUE && !queue.contains(name) && !key(name).equals(waitingFor)) {
			queue.add(name);
		}

		Style style = Style.EMPTY
				.withColor(fresh ? Formatting.GREEN : Formatting.GRAY)
				.withClickEvent(new ClickEvent.RunCommand("/bal " + name))
				.withHoverEvent(new HoverEvent.ShowText(Text.literal("Click to check " + name + "'s balance")));

		return Text.literal(" [$" + (fresh ? cached.amount() : "?") + "]").setStyle(style);
	}

	private void tick(MinecraftClient client) {
		long now = System.currentTimeMillis();
		if (waitingFor != null && now - lastSent > REPLY_WAIT_MS) waitingFor = null;

		if (!auto || queue.isEmpty() || waitingFor != null || now - lastSent < AUTO_GAP_MS) return;
		if (client.getNetworkHandler() == null || !onDonut()) return;

		String name = queue.poll();
		waitingFor = key(name);
		lastSent = now;
		client.getNetworkHandler().sendChatCommand("bal " + name);
	}

	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT);
	}
}
