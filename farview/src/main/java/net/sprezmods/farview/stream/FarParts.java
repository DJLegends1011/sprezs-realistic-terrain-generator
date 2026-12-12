package net.sprezmods.farview.stream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Messages larger than the game takes from a server (1 MiB), for the loaders that don't split them
 * themselves (Fabric on 1.21.1; NeoForge splits its own): a tile of a dense forest can be bigger.
 * The server sends such a message as pieces ({@link Part}), the player puts them together and takes
 * the message as if it had come whole.
 */
public final class FarParts {
	private static final Logger LOGGER = LoggerFactory.getLogger("sprezfarview");
	/** The most bytes a piece carries (with room under the game's limit for the rest of the packet). */
	static final int PIECE = 1_000_000;
	/** The most pieces a message comes in: enough for one of {@link FarPayloads#LARGE}, the most any takes. */
	private static final int MOST_PIECES = FarPayloads.LARGE / PIECE + 1;
	/** The most messages still coming, and the most bytes of them all, that are kept: past either, a server is sending what it never finishes. */
	private static final int MOST_COMING = 64, MOST_BYTES = FarPayloads.LARGE;
	/** The server's numbers for the messages it sends in pieces. */
	private static final AtomicInteger NUMBERS = new AtomicInteger();
	/** The player's messages still coming, by number: their pieces so far. */
	private static final Map<Integer, byte[][]> COMING = new HashMap<>();
	/** The bytes of all the pieces in {@link #COMING}. */
	private static int held;

	private FarParts() {
	}

	/** A piece of a message: its message's number, which piece of how many, the message's type, and the piece's bytes. */
	public record Part(int id, int index, int count, ResourceLocation kind, byte[] data) implements CustomPacketPayload {
		/** Its id among the messages. */
		static final Type<Part> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("sprezfarview", "part"));
		/** How it is written and read. */
		static final StreamCodec<FriendlyByteBuf, Part> CODEC = CustomPacketPayload.codec(Part::write, Part::new);

		/** Reads one. */
		Part(FriendlyByteBuf b) {
			this(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readResourceLocation(), b.readByteArray(PIECE + 64));
		}

		/** Writes it. */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(id);
			b.writeVarInt(index);
			b.writeVarInt(count);
			b.writeResourceLocation(kind);
			b.writeByteArray(data);
		}

		@Override
		public Type<Part> type() {
			return TYPE;
		}
	}

	/** The message as it goes: itself if it is small enough, else its pieces. */
	public static List<CustomPacketPayload> split(CustomPacketPayload payload) {
		FarPayloads.Kind<?> kind = kind(payload.type().id());
		if (kind == null || !kind.large()) {
			return List.of(payload);
		}
		byte[] bytes = encode(kind, payload);
		if (bytes.length <= PIECE) {
			return List.of(payload);
		}
		int id = NUMBERS.incrementAndGet(), count = (bytes.length + PIECE - 1) / PIECE;
		List<CustomPacketPayload> out = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			int from = i * PIECE;
			out.add(new Part(id, i, count, payload.type().id(), Arrays.copyOfRange(bytes, from, Math.min(bytes.length, from + PIECE))));
		}
		return out;
	}

	/**
	 * A piece come (on the client's thread): once all of its message's have, the message is taken.
	 * A server could send anything, so pieces that make no sense are dropped, what is kept of
	 * unfinished messages is limited, and a whole that can't be read is dropped too.
	 */
	static void received(Part p) {
		FarPayloads.Kind<?> kind = kind(p.kind());
		// (Only large messages are split: never a piece itself.)
		if (kind == null || !kind.large() || p.count() <= 0 || p.count() > MOST_PIECES || p.index() < 0 || p.index() >= p.count()) {
			return;
		}
		byte[][] pieces = COMING.get(p.id());
		if (pieces != null && (pieces.length != p.count() || pieces[p.index()] != null)) {
			drop(p.id());
			return;
		}
		if (held + p.data().length > MOST_BYTES || pieces == null && COMING.size() >= MOST_COMING) {
			LOGGER.warn("Far view: the server sends messages in pieces and doesn't finish them; what came of them is let go");
			clear();
			return;
		}
		if (pieces == null) {
			pieces = new byte[p.count()][];
			COMING.put(p.id(), pieces);
		}
		pieces[p.index()] = p.data();
		held += p.data().length;
		int length = 0;
		for (byte[] piece : pieces) {
			if (piece == null) {
				return;
			}
			length += piece.length;
		}
		drop(p.id());
		ByteBuf whole = Unpooled.buffer(length);
		for (byte[] piece : pieces) {
			whole.writeBytes(piece);
		}
		CustomPacketPayload message;
		try {
			message = kind.codec().decode(new FriendlyByteBuf(whole));
		} catch (RuntimeException e) {
			LOGGER.warn("Far view: a message from the server ({}) couldn't be read", p.kind(), e);
			return;
		}
		FarPayloads.toClient(message);
	}

	/** Lets go of what has come of a message. */
	private static void drop(int id) {
		byte[][] pieces = COMING.remove(id);
		if (pieces != null) {
			for (byte[] piece : pieces) {
				held -= piece == null ? 0 : piece.length;
			}
		}
	}

	/** The player has left the server: pieces still coming are let go. */
	public static void clear() {
		COMING.clear();
		held = 0;
	}

	/** The bytes kept of messages still coming. */
	static int held() {
		return held;
	}

	/** The kind of message the server sends players under this id, or null. */
	private static FarPayloads.Kind<?> kind(ResourceLocation id) {
		for (FarPayloads.Kind<?> k : FarPayloads.toClient()) {
			if (k.type().id().equals(id)) {
				return k;
			}
		}
		return null;
	}

	/** A message as it is written. */
	@SuppressWarnings("unchecked")
	private static <T extends CustomPacketPayload> byte[] encode(FarPayloads.Kind<T> kind, CustomPacketPayload payload) {
		FriendlyByteBuf b = new FriendlyByteBuf(Unpooled.buffer());
		try {
			kind.codec().encode(b, (T) payload);
			byte[] out = new byte[b.readableBytes()];
			b.readBytes(out);
			return out;
		} finally {
			b.release();
		}
	}
}
