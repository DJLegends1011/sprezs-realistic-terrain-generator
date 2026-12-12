package net.sprezmods.farview.stream;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * What a server streaming the far land and its players' far views say to each other (StreamServer,
 * StreamClient). As a world opens, the player says it can draw the far land ({@link Hi}); the
 * server answers with the world's id ({@link Hello}); the player says what it keeps of that world
 * ({@link Join}), the server whether that still stands ({@link Welcome}), then the changed chunks it
 * keeps ({@link EditIndex}). From then the player asks for tiles ({@link Ask}), and the server sends
 * them ({@link Tile}), with the names of the states and biomes they number as it first uses them
 * ({@link Palette}), and each changed chunk as it changes ({@link Edit}).
 */
public final class FarPayloads {
	/** The protocol's version: a player and a server speaking others don't stream. */
	public static final int PROTOCOL = 1;
	/** The most bytes a tile may take (one of a block a column's groups in a dense forest is about 1 MB). */
	public static final int LARGE = 64 << 20;

	private FarPayloads() {
	}

	/** The type of the message named path (its id sprezfarview:path). */
	private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String path) {
		return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("sprezfarview", path));
	}

	/** A kind of message: its type, how it is written, and whether it may be larger than the game's own limit (LARGE). */
	public record Kind<T extends CustomPacketPayload>(CustomPacketPayload.Type<T> type, StreamCodec<FriendlyByteBuf, T> codec, boolean large) {
	}

	/**
	 * The messages players send the server, and the server players: each loader registers them as
	 * the game starts. (Made when asked: as static lists they could be made while a message's class
	 * was still being set up, its type not yet there.)
	 */
	public static List<Kind<?>> toServer() {
		return List.of(new Kind<>(Hi.TYPE, Hi.CODEC, false), new Kind<>(Join.TYPE, Join.CODEC, false),
			new Kind<>(Ask.TYPE, Ask.CODEC, false), new Kind<>(AskEdits.TYPE, AskEdits.CODEC, false));
	}

	/** The messages the server sends its players (made when asked, as toServer()'s are). */
	public static List<Kind<?>> toClient() {
		return List.of(new Kind<>(Hello.TYPE, Hello.CODEC, false), new Kind<>(Welcome.TYPE, Welcome.CODEC, false),
			new Kind<>(Palette.TYPE, Palette.CODEC, true), new Kind<>(Tile.TYPE, Tile.CODEC, true), new Kind<>(EditIndex.TYPE, EditIndex.CODEC, true),
			new Kind<>(Edit.TYPE, Edit.CODEC, true), new Kind<>(FarParts.Part.TYPE, FarParts.Part.CODEC, false));
	}

	/** What handles each type of message, on the server and in a player's game (onServer, onClient). */
	private static final Map<CustomPacketPayload.Type<?>, BiConsumer<CustomPacketPayload, ServerPlayer>> SERVER = new ConcurrentHashMap<>();
	private static final Map<CustomPacketPayload.Type<?>, Consumer<CustomPacketPayload>> CLIENT = new ConcurrentHashMap<>();

	/** What the server does with a message of this type from a player (StreamServer). */
	@SuppressWarnings("unchecked")
	static <T extends CustomPacketPayload> void onServer(CustomPacketPayload.Type<T> type, BiConsumer<T, ServerPlayer> handler) {
		SERVER.put(type, (p, player) -> handler.accept((T) p, player));
	}

	/** What the player's far view does with a message of this type from the server (StreamClient). */
	@SuppressWarnings("unchecked")
	static <T extends CustomPacketPayload> void onClient(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
		CLIENT.put(type, p -> handler.accept((T) p));
	}

	/** By the loader, on the server's thread: a player's message. */
	public static void toServer(CustomPacketPayload payload, ServerPlayer player) {
		BiConsumer<CustomPacketPayload, ServerPlayer> h = SERVER.get(payload.type());
		if (h != null) {
			h.accept(payload, player);
		}
	}

	/** By the loader, on the client's thread: the server's message. */
	public static void toClient(CustomPacketPayload payload) {
		if (payload instanceof FarParts.Part part) {
			FarParts.received(part);
			return;
		}
		Consumer<CustomPacketPayload> h = CLIENT.get(payload.type());
		if (h != null) {
			h.accept(payload);
		}
	}

	/** A player's far view can draw the far land from the server (it speaks protocol). */
	record Hi(int protocol) implements CustomPacketPayload {
		/**
		 * Every message has these two: its type (this one's id is sprezfarview:hi), and its codec, which
		 * writes with write and reads with the constructor taking the bytes.
		 */
		static final Type<Hi> TYPE = named("hi");
		static final StreamCodec<FriendlyByteBuf, Hi> CODEC = CustomPacketPayload.codec(Hi::write, Hi::new);

		/** Read as {@link #write} writes it. */
		Hi(FriendlyByteBuf b) {
			this(b.readVarInt());
		}

		/** On the wire: the protocol (a varint). */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(protocol);
		}

		@Override
		public Type<Hi> type() {
			return TYPE;
		}
	}

	/** The server streams the far land of the world it calls world (what a player keeps of it is kept under that), described so. */
	record Hello(int protocol, UUID world, String describe) implements CustomPacketPayload {
		static final Type<Hello> TYPE = named("hello");
		static final StreamCodec<FriendlyByteBuf, Hello> CODEC = CustomPacketPayload.codec(Hello::write, Hello::new);

		/** Read as {@link #write} writes it. */
		Hello(FriendlyByteBuf b) {
			this(b.readVarInt(), b.readUUID(), b.readUtf());
		}

		/** On the wire: the protocol (a varint), the world's id (16 bytes), describe (a string). */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(protocol);
			b.writeUUID(world);
			b.writeUtf(describe);
		}

		@Override
		public Type<Hello> type() {
			return TYPE;
		}
	}

	/** What the player keeps of the world: how many states and biomes it has the names of, and their hash (StreamPalette). */
	record Join(UUID world, int states, int biomes, long hash) implements CustomPacketPayload {
		static final Type<Join> TYPE = named("join");
		static final StreamCodec<FriendlyByteBuf, Join> CODEC = CustomPacketPayload.codec(Join::write, Join::new);

		/** Read as {@link #write} writes it. */
		Join(FriendlyByteBuf b) {
			this(b.readUUID(), b.readVarInt(), b.readVarInt(), b.readLong());
		}

		/** On the wire: the world's id (16 bytes), states and biomes (varints), the hash (8 bytes). */
		void write(FriendlyByteBuf b) {
			b.writeUUID(world);
			b.writeVarInt(states);
			b.writeVarInt(biomes);
			b.writeLong(hash);
		}

		@Override
		public Type<Join> type() {
			return TYPE;
		}
	}

	/** Whether what the player keeps of the world stands (else it throws it away and starts afresh). */
	record Welcome(boolean keep) implements CustomPacketPayload {
		static final Type<Welcome> TYPE = named("welcome");
		static final StreamCodec<FriendlyByteBuf, Welcome> CODEC = CustomPacketPayload.codec(Welcome::write, Welcome::new);

		/** Read as {@link #write} writes it. */
		Welcome(FriendlyByteBuf b) {
			this(b.readBoolean());
		}

		/** On the wire: keep (a byte). */
		void write(FriendlyByteBuf b) {
			b.writeBoolean(keep);
		}

		@Override
		public Type<Welcome> type() {
			return TYPE;
		}
	}

	/** The names of the stream's states from number statesFrom on, and of its biomes from biomesFrom on. */
	record Palette(int statesFrom, List<String> states, int biomesFrom, List<String> biomes) implements CustomPacketPayload {
		static final Type<Palette> TYPE = named("palette");
		static final StreamCodec<FriendlyByteBuf, Palette> CODEC = CustomPacketPayload.codec(Palette::write, Palette::new);

		/** Read as {@link #write} writes it. */
		Palette(FriendlyByteBuf b) {
			this(b.readVarInt(), strings(b), b.readVarInt(), strings(b));
		}

		/**
		 * On the wire: statesFrom (a varint) and the state names, then biomesFrom and the biome names;
		 * each list of names as how many (a varint), then the strings.
		 */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(statesFrom);
			strings(b, states);
			b.writeVarInt(biomesFrom);
			strings(b, biomes);
		}

		@Override
		public Type<Palette> type() {
			return TYPE;
		}
	}

	/**
	 * A tile asked for, as FarSource.lod or trees would be (kind: TileCodec's), numbered by the
	 * player for the answer, and how much it is wanted (Ranked: about its distance in blocks).
	 */
	record Ask(int id, byte kind, int x0, int z0, int n, int stride, float rank) implements CustomPacketPayload {
		static final Type<Ask> TYPE = named("ask");
		static final StreamCodec<FriendlyByteBuf, Ask> CODEC = CustomPacketPayload.codec(Ask::write, Ask::new);

		/** Read as {@link #write} writes it. */
		Ask(FriendlyByteBuf b) {
			this(b.readVarInt(), b.readByte(), b.readInt(), b.readInt(), b.readVarInt(), b.readVarInt(), b.readFloat());
		}

		/**
		 * On the wire: id (a varint), kind (a byte), x0 and z0 (4 bytes each), n and stride (varints),
		 * rank (4 bytes).
		 */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(id);
			b.writeByte(kind);
			b.writeInt(x0);
			b.writeInt(z0);
			b.writeVarInt(n);
			b.writeVarInt(stride);
			b.writeFloat(rank);
		}

		/** The tile asked for, as the server's memory and disk key it. */
		TileStore.Key key() {
			return new TileStore.Key(kind, x0, z0, n, stride);
		}

		@Override
		public Type<Ask> type() {
			return TYPE;
		}
	}

	/** Tile id as asked for, packed (TileCodec); empty if the server couldn't make it. */
	record Tile(int id, byte[] data) implements CustomPacketPayload {
		static final Type<Tile> TYPE = named("tile");
		static final StreamCodec<FriendlyByteBuf, Tile> CODEC = CustomPacketPayload.codec(Tile::write, Tile::new);

		/** Read as {@link #write} writes it; data said to be longer than LARGE is refused. */
		Tile(FriendlyByteBuf b) {
			this(b.readVarInt(), b.readByteArray(LARGE));
		}

		/** On the wire: id (a varint), then data (how many bytes as a varint, then the bytes). */
		void write(FriendlyByteBuf b) {
			b.writeVarInt(id);
			b.writeByteArray(data);
		}

		@Override
		public Type<Tile> type() {
			return TYPE;
		}
	}

	/** Every changed chunk the server keeps (ChunkPos.pack), with a stamp of how each stands. */
	record EditIndex(long[] keys, int[] stamps) implements CustomPacketPayload {
		static final Type<EditIndex> TYPE = named("edit_index");
		static final StreamCodec<FriendlyByteBuf, EditIndex> CODEC = CustomPacketPayload.codec(EditIndex::write, EditIndex::new);

		/** Read as {@link #write} writes it. */
		EditIndex(FriendlyByteBuf b) {
			this(b.readLongArray(), b.readVarIntArray());
		}

		/**
		 * On the wire: how many keys (a varint), then the keys (8 bytes each); how many stamps, then the
		 * stamps (a varint each).
		 */
		void write(FriendlyByteBuf b) {
			b.writeLongArray(keys);
			b.writeVarIntArray(stamps);
		}

		@Override
		public Type<EditIndex> type() {
			return TYPE;
		}
	}

	/** Changed chunks the player wants (a few thousand at most a time: the server takes no more than 32 kB from a player at once). */
	record AskEdits(long[] keys) implements CustomPacketPayload {
		static final Type<AskEdits> TYPE = named("ask_edits");
		static final StreamCodec<FriendlyByteBuf, AskEdits> CODEC = CustomPacketPayload.codec(AskEdits::write, AskEdits::new);
		/**
		 * The most chunks one message asks for (24 kB of keys): a player asks in parts of this many, and
		 * the server ignores a message with more.
		 */
		static final int MOST = 3000;

		/** Read as {@link #write} writes it. */
		AskEdits(FriendlyByteBuf b) {
			this(b.readLongArray());
		}

		/** On the wire: how many keys (a varint), then the keys (8 bytes each). */
		void write(FriendlyByteBuf b) {
			b.writeLongArray(keys);
		}

		@Override
		public Type<AskEdits> type() {
			return TYPE;
		}
	}

	/** A changed chunk as it stands, its columns packed (TileCodec); empty if it is changed no longer. */
	record Edit(long key, int stamp, byte[] data) implements CustomPacketPayload {
		static final Type<Edit> TYPE = named("edit");
		static final StreamCodec<FriendlyByteBuf, Edit> CODEC = CustomPacketPayload.codec(Edit::write, Edit::new);

		/** Read as {@link #write} writes it; data said to be longer than LARGE is refused. */
		Edit(FriendlyByteBuf b) {
			this(b.readLong(), b.readInt(), b.readByteArray(LARGE));
		}

		/** On the wire: key (8 bytes), stamp (4), then data (how many bytes as a varint, then the bytes). */
		void write(FriendlyByteBuf b) {
			b.writeLong(key);
			b.writeInt(stamp);
			b.writeByteArray(data);
		}

		@Override
		public Type<Edit> type() {
			return TYPE;
		}
	}

	/**
	 * A list of strings read: how many (a varint), then each. The count is the sender's word: room is
	 * set aside for no more than 4096 before they are read.
	 */
	private static List<String> strings(FriendlyByteBuf b) {
		int n = b.readVarInt();
		List<String> list = new ArrayList<>(Math.min(n, 4096));
		for (int i = 0; i < n; i++) {
			list.add(b.readUtf());
		}
		return list;
	}

	/** A list of strings written, as strings(b) reads it. */
	private static void strings(FriendlyByteBuf b, List<String> list) {
		b.writeVarInt(list.size());
		for (String s : list) {
			b.writeUtf(s);
		}
	}
}
