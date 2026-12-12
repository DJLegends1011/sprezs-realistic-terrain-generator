package net.sprezmods.farview.stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * FarParts sends a message too large for the game in pieces, and the player puts them together. A
 * large tile must arrive as it was sent, and nothing a server sends in pieces may crash the
 * player's game or fill its memory.
 */
class FarPartsTest {
	private static final ResourceLocation TILE = FarPayloads.Tile.TYPE.id();

	private final List<FarPayloads.Tile> got = new ArrayList<>();

	@BeforeEach
	void listen() {
		FarParts.clear();
		FarPayloads.onClient(FarPayloads.Tile.TYPE, got::add);
	}

	private static FarPayloads.Tile tile(int bytes) {
		byte[] data = new byte[bytes];
		new Random(7).nextBytes(data);
		return new FarPayloads.Tile(12, data);
	}

	private static FarParts.Part piece(int id, int index, int count, byte[] data) {
		return new FarParts.Part(id, index, count, TILE, data);
	}

	@Test
	void aSmallMessageGoesAsItIs() {
		FarPayloads.Tile tile = tile(1000);
		List<CustomPacketPayload> sent = FarParts.split(tile);
		assertEquals(1, sent.size());
		assertSame(tile, sent.get(0));
	}

	@Test
	void aLargeMessageArrivesAsItWasSentWhateverOrderItsPiecesComeIn() {
		FarPayloads.Tile tile = tile(5 * FarParts.PIECE / 2);
		List<CustomPacketPayload> sent = new ArrayList<>(FarParts.split(tile));
		assertEquals(3, sent.size());
		Collections.reverse(sent);
		sent.forEach(FarPayloads::toClient);
		assertEquals(1, got.size());
		assertEquals(12, got.get(0).id());
		assertArrayEquals(tile.data(), got.get(0).data());
		assertEquals(0, FarParts.held());
	}

	@Test
	void twoMessagesComingAtOnceAreKeptApart() {
		List<CustomPacketPayload> a = FarParts.split(tile(3 * FarParts.PIECE / 2)), b = FarParts.split(tile(3 * FarParts.PIECE / 2));
		FarPayloads.toClient(a.get(0));
		FarPayloads.toClient(b.get(0));
		FarPayloads.toClient(b.get(1));
		FarPayloads.toClient(a.get(1));
		assertEquals(2, got.size());
	}

	@Test
	void messagesNeverFinishedDoNotFillThePlayersMemory() {
		byte[] data = new byte[FarParts.PIECE];
		for (int id = 0; id < 1000; id++) {
			FarParts.received(piece(id, 0, 2, data));
			assertTrue(FarParts.held() <= FarPayloads.LARGE, "keeping " + FarParts.held() + " bytes");
		}
		// Nor do empty pieces of ever more messages.
		for (int id = 0; id < 100_000; id++) {
			FarParts.received(piece(id, 0, 60, new byte[0]));
		}
		// And a message sent whole after all that still arrives.
		FarParts.split(tile(3 * FarParts.PIECE / 2)).forEach(p -> FarParts.received((FarParts.Part) p));
		assertEquals(1, got.size());
	}

	@Test
	void piecesThatMakeNoSenseAreDropped() {
		byte[] data = new byte[10];
		FarParts.received(piece(1, 0, 0, data));
		FarParts.received(piece(1, 0, -3, data));
		FarParts.received(piece(1, 5, 3, data));
		FarParts.received(piece(1, -1, 3, data));
		// More pieces than any message has.
		FarParts.received(piece(1, 0, 4096, data));
		// Of no message there is.
		FarParts.received(new FarParts.Part(1, 0, 2, ResourceLocation.fromNamespaceAndPath("sprezfarview", "nothing"), data));
		assertEquals(0, FarParts.held());
		// A piece come twice, or one that says its message has another number of pieces, ends its message.
		FarParts.received(piece(2, 0, 2, data));
		FarParts.received(piece(2, 0, 2, data));
		FarParts.received(piece(3, 0, 2, data));
		FarParts.received(piece(3, 1, 3, data));
		assertEquals(0, FarParts.held());
		assertEquals(0, got.size());
	}

	@Test
	void aPieceIsNeverMadeOfPieces() {
		FarParts.received(new FarParts.Part(1, 0, 1, FarParts.Part.TYPE.id(), new byte[10]));
		assertEquals(0, FarParts.held());
		assertEquals(0, got.size());
	}

	@Test
	void aWholeThatCannotBeReadIsDropped() {
		// (Read on the player's own thread: thrown there, it would end the game.)
		FarParts.received(piece(1, 0, 1, new byte[0]));
		FarParts.received(piece(2, 0, 1, new byte[] { (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF }));
		FarParts.received(new FarParts.Part(3, 0, 1, FarPayloads.Palette.TYPE.id(), new byte[] { 0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F }));
		assertEquals(0, got.size());
		assertEquals(0, FarParts.held());
	}
}
