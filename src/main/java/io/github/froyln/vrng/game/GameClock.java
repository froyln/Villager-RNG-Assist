package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.RemoteClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure client-side tick clock and packet observer.
 *
 * <p>Uses ONLY standard client-received packets ({@code WorldTimeS2CPacket},
 * {@code SoundEventS2CPacket}, {@code CustomSoundEventS2CPacket}) and client-sent
 * packets. Treats singleplayer identically to a 0-ping server—no server hooks or
 * server-side world access.
 */
public final class GameClock {
	public static final class SoundRecord {
		public final String name;
		public final float pitch;
		public final double x, y, z;
		public final long arrivalNs;
		public final long serverTick;
		/** The villager answered a click on the result slot: a completed trade. */
		public final boolean trade;

		SoundRecord(String name, float pitch, double x, double y, double z, long arrivalNs, long serverTick, boolean trade) {
			this.name = name;
			this.pitch = pitch;
			this.x = x;
			this.y = y;
			this.z = z;
			this.arrivalNs = arrivalNs;
			this.serverTick = serverTick;
			this.trade = trade;
		}

		/** Idle sound the villager makes by itself; its name depends on whether it has a customer. */
		public boolean isAmbient() {
			return name.endsWith(".ambient") || name.endsWith(".trading");
		}

		public boolean isTradeOrClick() {
			return name.endsWith(".yes") || name.endsWith(".no");
		}
	}

	/** True when connected to a remote server; false on 0-ping local connections. */
	public static volatile boolean remote;
	/** Latest time-of-day received in WorldTimeS2CPacket (negative means daylight cycle is stopped). */
	public static volatile long packetTimeOfDay = -1L;
	public static volatile boolean packetDaylightStopped;
	/** Server tick of {@link #packetTimeOfDay}, which is up to a second old. */
	public static volatile long packetTimeTick;

	/** Client-side send timestamps for close & interact packets. */
	public static volatile long lastClientCloseNs = 0L;
	public static volatile long lastClientCloseEstTick = -1L;
	public static volatile long lastClientCloseSeq = 0L;

	public static volatile long lastClientInteractNs = 0L;
	public static volatile long lastClientInteractEstTick = -1L;
	/** Network id of the entity last right-clicked, or -1. */
	public static volatile int lastInteractEntityId = -1;

	public static volatile int lastClickSlot = -1;
	public static volatile long lastClickNs = 0L;
	/** Timestamp of the most recent click on result slot 2 (never clobbered by deposit clicks). */
	public static volatile long lastResultClickNs = 0L;

	/** Pending click actionIds -> send timestamps for exact ClickSlot -> MenuConfirm RTT matching. */
	private static final int PENDING_MASK = 15;
	private static final short[] pendingActionIds = new short[PENDING_MASK + 1];
	private static final long[] pendingSendNs = new long[PENDING_MASK + 1];
	private static int pendingCursor;

	/** Rolling RTT samples (ms) measured from matched ClickSlot -> MenuConfirm pairs. */
	private static final long[] rttSamplesMs = new long[16];
	private static int rttCount;
	private static int rttCursor;

	/** Tab-list ping, used until a click has been measured. */
	public static volatile long tabPingMs;

	private static final List<SoundRecord> sounds = new ArrayList<>();
	private static long soundBaseIndex = 0L;

	private GameClock() {
	}

	public static void clear() {
		synchronized (sounds) {
			sounds.clear();
			soundBaseIndex = 0L;
		}
		remote = false;
		tabPingMs = 0L;
		packetTimeOfDay = -1L;
		packetDaylightStopped = false;
		RemoteClock.clear();
		lastClientCloseNs = 0L;
		lastClientCloseEstTick = -1L;
		lastClientCloseSeq = 0L;
		lastClientInteractNs = 0L;
		lastClientInteractEstTick = -1L;
		lastInteractEntityId = -1;
		lastClickSlot = -1;
		lastClickNs = 0L;
		lastResultClickNs = 0L;
		synchronized (rttSamplesMs) {
			rttCount = 0;
			rttCursor = 0;
			pendingCursor = 0;
			for (int i = 0; i < pendingSendNs.length; i++) pendingSendNs[i] = 0L;
		}
	}

	/** Called on the Netty thread when WorldTimeS2CPacket arrives on the client. */
	public static void onWorldTimePacket(long totalWorldTime, long timeOfDay, boolean isLocal, long nowNs) {
		remote = !isLocal;
		packetDaylightStopped = timeOfDay < 0L;
		packetTimeOfDay = Math.abs(timeOfDay);
		packetTimeTick = totalWorldTime + 1L;
		RemoteClock.anchor(totalWorldTime + 1L, nowNs);
	}

	/** Called on the Netty thread when a villager sound packet arrives on the client. */
	public static void onSoundPacket(String path, float pitch, double x, double y, double z, boolean isLocal, long nowNs) {
		if (path == null) return;
		if (!path.startsWith("entity.villager.")) return;
		if (!(path.endsWith(".ambient") || path.endsWith(".trading")
				|| path.endsWith(".yes") || path.endsWith(".no"))) return;
		remote = !isLocal;
		long tick = RemoteClock.soundTick(nowNs);
		synchronized (sounds) {
			sounds.add(new SoundRecord(path, pitch, x, y, z, nowNs, tick, answersResultClick(path, nowNs)));
			if (sounds.size() > 4096) {
				sounds.subList(0, 1024).clear();
				soundBaseIndex += 1024L;
			}
		}
	}

	/**
	 * A trade sound follows its result click by at least the round trip. Anything sooner belongs to
	 * an earlier click, usually the payment that was put in just before.
	 */
	private static boolean answersResultClick(String path, long nowNs) {
		long clicked = lastResultClickNs;
		if (clicked <= 0L || !path.endsWith(".yes")) return false;
		long rttNs = Math.max(0L, measuredRttMs()) * 1_000_000L;
		long delay = nowNs - clicked;
		return delay >= rttNs - 10_000_000L && delay >= 0L && delay < 600_000_000L + rttNs;
	}

	/** Called on the Netty thread when InventoryMenuConfirmS2CPacket arrives on the client. */
	public static void onMenuConfirmPacket(short actionId, boolean isLocal, long nowNs) {
		if (isLocal) return;
		synchronized (rttSamplesMs) {
			long sent = 0L;
			for (int i = 0; i < pendingActionIds.length; i++) {
				if (pendingSendNs[i] > 0L && pendingActionIds[i] == actionId) {
					sent = pendingSendNs[i];
					pendingSendNs[i] = 0L;
					break;
				}
			}
			if (sent <= 0L) return;
			long deltaMs = (nowNs - sent) / 1_000_000L;
			if (deltaMs < 1L || deltaMs > 2000L) return;
			rttSamplesMs[rttCursor] = deltaMs;
			rttCursor = (rttCursor + 1) % rttSamplesMs.length;
			if (rttCount < rttSamplesMs.length) rttCount++;
		}
	}

	/**
	 * Minimum observed ClickSlot -> MenuConfirm latency in ms (strips out [0..50 ms] server
	 * tick wait to approximate true network RTT), or -1 if no samples yet.
	 */
	public static long measuredRttMs() {
		synchronized (rttSamplesMs) {
			if (rttCount == 0) return -1L;
			long min = Long.MAX_VALUE;
			for (int i = 0; i < rttCount; i++) {
				if (rttSamplesMs[i] < min) min = rttSamplesMs[i];
			}
			return min;
		}
	}

	/**
	 * Best known round trip in ms, 0 on local connections. Clicks leave on client ticks and are
	 * answered on server ticks, so every measurement contains nearly the same wait of 0..50 ms and
	 * the minimum does not remove it. The tab-list ping has no such wait and decides within that range.
	 */
	public static long rttMs() {
		if (!remote) return 0L;
		long measured = measuredRttMs(), tab = tabPingMs;
		if (measured < 0L) return tab;
		if (tab > 0L && tab >= measured - 50L) return Math.min(tab, measured);
		return Math.max(0L, measured - 20L); // no usable tab ping: assume the usual wait
	}

	/**
	 * Server tick that processes a packet sent at {@code nowNs}. The tick clock runs on packet
	 * arrival time, so it is one trip behind and the packet needs another: a full round trip.
	 */
	private static long processedTick(long nowNs) {
		long cur = serverTickAt(nowNs + rttMs() * 1_000_000L);
		return cur > 0 ? cur + 1L : -1L;
	}

	/** Called when the client sends CloseInventoryMenuC2SPacket. */
	public static void onClientSendClose(long nowNs) {
		lastClientCloseNs = nowNs;
		lastClientCloseEstTick = processedTick(nowNs);
		lastClientCloseSeq++;
	}

	/** Called when the client right-clicks an entity. */
	public static void onClientSendInteract(int entityId, long nowNs) {
		// Holding the button keeps sending until the GUI shows up, but the first click opens it.
		if (entityId == lastInteractEntityId && lastClientInteractNs > lastClientCloseNs
				&& nowNs - lastClientInteractNs < 1_000_000_000L) return;
		lastInteractEntityId = entityId;
		lastClientInteractNs = nowNs;
		lastClientInteractEstTick = processedTick(nowNs);
	}

	/** Called when the client sends InventoryMenuClickSlotC2SPacket. */
	public static void onClientSendClick(int slot, short actionId, long nowNs) {
		lastClickSlot = slot;
		lastClickNs = nowNs;
		if (slot == 2) lastResultClickNs = nowNs;
		synchronized (rttSamplesMs) {
			int idx = pendingCursor & PENDING_MASK;
			pendingActionIds[idx] = actionId;
			pendingSendNs[idx] = nowNs;
			pendingCursor++;
		}
	}

	/** Time of day when server tick {@code tick} starts. */
	public static long timeOfDayAt(long tick) {
		return packetDaylightStopped ? packetTimeOfDay : packetTimeOfDay + (tick - packetTimeTick);
	}

	public static boolean ready() {
		return RemoteClock.ready();
	}

	/** True when a WorldTimeS2CPacket arrived within the last 2.5 seconds (server not lagging). */
	public static boolean clockFresh() {
		return RemoteClock.fresh(System.nanoTime(), 2_500_000_000L);
	}

	public static long currentTick() {
		return RemoteClock.tickNow(System.nanoTime());
	}

	/** Estimated nanoTime at which server tick {@code tick} starts. */
	public static long startTimeNs(long tick) {
		return RemoteClock.startOf(tick);
	}

	public static long serverTickAt(long nano) {
		return RemoteClock.tickNow(nano);
	}

	/** Monotonic total count of villager sounds recorded since connect. */
	public static long soundTotalCount() {
		synchronized (sounds) {
			return soundBaseIndex + sounds.size();
		}
	}

	/** Returns all sounds from monotonic index {@code cursor} onward, and writes the new cursor into {@code nextCursor[0]}. */
	public static List<SoundRecord> soundsSince(long cursor, long[] nextCursor) {
		synchronized (sounds) {
			long total = soundBaseIndex + sounds.size();
			nextCursor[0] = total;
			long start = Math.max(cursor, soundBaseIndex);
			if (start >= total) return Collections.emptyList();
			int from = (int) (start - soundBaseIndex);
			return new ArrayList<>(sounds.subList(from, sounds.size()));
		}
	}
}
