package io.github.froyln.vrng.game;

import io.github.froyln.vrng.core.RemoteClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tracks the server tick clock (exact integrated server ticks in singleplayer, or
 * {@link RemoteClock} estimates on remote servers) and records timestamped villager sounds
 * and player GUI actions.
 */
public final class GameClock {
	public static final class SoundRecord {
		public final String name;
		public final float pitch;
		public final double x, y, z;
		public final long arrivalNs;
		public final long serverTick;

		SoundRecord(String name, float pitch, double x, double y, double z, long arrivalNs, long serverTick) {
			this.name = name;
			this.pitch = pitch;
			this.x = x;
			this.y = y;
			this.z = z;
			this.arrivalNs = arrivalNs;
			this.serverTick = serverTick;
		}

		public boolean isAmbient() {
			return name.endsWith(".ambient");
		}

		public boolean isYes() {
			return name.endsWith(".yes");
		}

		public boolean isTradeOrClick() {
			return name.endsWith(".yes") || name.endsWith(".no") || name.endsWith(".trading");
		}
	}

	private static final int SRV_MASK = 8191;
	private static final long[] serverStartNs = new long[SRV_MASK + 1];
	public static volatile long serverTick;
	public static volatile boolean remote;

	/** Exact server tick when the integrated server processed CloseInventoryMenuC2SPacket. */
	public static volatile long lastServerCloseTick = -1L;
	public static volatile long lastServerCloseSeq = 0L;

	/** Exact server tick when the integrated server processed PlayerInteractEntityC2SPacket. */
	public static volatile long lastServerInteractTick = -1L;
	public static volatile long lastServerInteractSeq = 0L;

	/** Client-side send timestamps for close & interact packets (works in SP and MP). */
	public static volatile long lastClientCloseNs = 0L;
	public static volatile long lastClientCloseEstTick = -1L;
	public static volatile long lastClientCloseSeq = 0L;

	public static volatile long lastClientInteractNs = 0L;
	public static volatile long lastClientInteractSeq = 0L;

	public static volatile int lastClickSlot = -1;
	public static volatile long lastClickNs = 0L;

	private static final List<SoundRecord> sounds = new ArrayList<>();
	private static long soundBaseIndex = 0L;

	private GameClock() {
	}

	public static void clear() {
		synchronized (sounds) {
			sounds.clear();
			soundBaseIndex = 0L;
		}
		serverTick = 0L;
		remote = false;
		RemoteClock.clear();
		lastServerCloseTick = -1L;
		lastServerCloseSeq = 0L;
		lastServerInteractTick = -1L;
		lastServerInteractSeq = 0L;
		lastClientCloseNs = 0L;
		lastClientCloseEstTick = -1L;
		lastClientCloseSeq = 0L;
		lastClientInteractNs = 0L;
		lastClientInteractSeq = 0L;
		lastClickSlot = -1;
		lastClickNs = 0L;
	}

	/** Called at HEAD of MinecraftServer.tick() on the integrated server thread. */
	public static void onIntegratedServerTickStart() {
		remote = false;
		long n = serverTick + 1L;
		serverStartNs[(int) (n & SRV_MASK)] = System.nanoTime();
		serverTick = n;
	}

	/** Called at HEAD of ServerPlayNetworkHandler.handleCloseInventoryMenu() on the server thread. */
	public static void onIntegratedServerCloseMenu() {
		lastServerCloseTick = serverTick;
		lastServerCloseSeq++;
	}

	/** Called at HEAD of ServerPlayNetworkHandler.handleInteractEntity() on the server thread. */
	public static void onIntegratedServerInteractEntity() {
		lastServerInteractTick = serverTick;
		lastServerInteractSeq++;
	}

	/** Called on the Netty thread when WorldTimeS2CPacket arrives on the client. */
	public static void onWorldTimePacket(long totalWorldTime, boolean isLocal, long nowNs) {
		if (!isLocal) {
			remote = true;
			RemoteClock.anchor(totalWorldTime + 1L, nowNs);
		}
	}

	/** Called on the Netty thread when a villager sound packet arrives on the client. */
	public static void onSoundPacket(String path, float pitch, double x, double y, double z, boolean isLocal, long nowNs) {
		if (path == null) return;
		if (!path.startsWith("entity.villager.")) return;
		if (!(path.endsWith(".ambient") || path.endsWith(".trading")
				|| path.endsWith(".yes") || path.endsWith(".no"))) return;
		if (!isLocal) remote = true;
		long tick = serverTickAt(nowNs);
		synchronized (sounds) {
			sounds.add(new SoundRecord(path, pitch, x, y, z, nowNs, tick));
			if (sounds.size() > 4096) {
				sounds.subList(0, 1024).clear();
				soundBaseIndex += 1024L;
			}
		}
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

	/** Called when the client sends CloseInventoryMenuC2SPacket. */
	public static void onClientSendClose(long nowNs) {
		lastClientCloseNs = nowNs;
		// Packet sent during tick T is processed by the server at the start of tick T+1.
		long cur = serverTickAt(nowNs);
		lastClientCloseEstTick = cur > 0 ? cur + 1L : -1L;
		lastClientCloseSeq++;
	}

	/** Called when the client sends PlayerInteractEntityC2SPacket. */
	public static void onClientSendInteract(long nowNs) {
		lastClientInteractNs = nowNs;
		lastClientInteractSeq++;
	}

	/** Called when the client sends InventoryMenuClickSlotC2SPacket. */
	public static void onClientSendClick(int slot, long nowNs) {
		lastClickSlot = slot;
		lastClickNs = nowNs;
	}

	public static boolean ready() {
		return remote ? RemoteClock.ready() : serverTick > 0L;
	}

	public static long currentTick() {
		return remote ? RemoteClock.tickNow(System.nanoTime()) : serverTick;
	}

	/** Estimated nanoTime at which server tick {@code tick} starts. */
	public static long startTimeNs(long tick) {
		if (remote) return RemoteClock.startOf(tick);
		long last = serverTick;
		if (last <= 0L) return 0L;
		if (tick <= last && tick > last - SRV_MASK) {
			long t = serverStartNs[(int) (tick & SRV_MASK)];
			if (t != 0L) return t;
		}
		long lastStart = serverStartNs[(int) (last & SRV_MASK)];
		return lastStart + (tick - last) * 50_000_000L;
	}

	public static long serverTickAt(long nano) {
		if (remote) return RemoteClock.tickNow(nano);
		long last = serverTick;
		if (last <= 0L) return -1L;
		long oldest = Math.max(1L, last - SRV_MASK + 2L);
		for (long s = last; s >= oldest; --s) {
			long t0 = serverStartNs[(int) (s & SRV_MASK)];
			if (t0 == 0L) break;
			if (t0 <= nano) return s;
		}
		return last;
	}
}
