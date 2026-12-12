package net.sprezmods.farview.stream;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.sprezmods.farview.FarPlatform;
import org.slf4j.LoggerFactory;

/**
 * A server's settings for streaming the far land to its players (StreamServer), kept in
 * config/sprezfarview-server.json and written with their defaults on first start. Off by default:
 * an owner turns it on ({@code "stream": true}, or {@code -Dsprezfarview.stream=true}). A
 * singleplayer world opened to LAN streams to the players who join it if it is on in that game.
 */
public final class StreamSettings {
	private static final Path FILE = FarPlatform.get().configDir().resolve("sprezfarview-server.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** Whether the server sends its players' far views the far land. */
	public boolean stream = false;
	/** Threads sampling tiles from the world's generator (0: a quarter of the processors, at least 2). */
	public int threads = 0;
	/** The most bytes a second sent to a player (0: no limit). */
	public int bytesPerSecond = 4_000_000;
	/** Tiles kept in memory (MB), for the players asking next. */
	public int memoryMegabytes = 256;
	/** Tiles kept on disk with the world (MB): past it, they are thrown away as the server starts, and sampled again as asked for. */
	public int diskMegabytes = 8192;

	/** The settings, read now (written with the defaults if the file isn't there). */
	static StreamSettings read() {
		StreamSettings s = null;
		if (Files.isRegularFile(FILE)) {
			try (Reader r = Files.newBufferedReader(FILE)) {
				s = GSON.fromJson(r, StreamSettings.class);
			} catch (IOException | JsonParseException e) {
				LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't read {}; streaming as by default", FILE, e);
			}
		} else {
			s = new StreamSettings();
			try {
				Files.createDirectories(FILE.getParent());
				try (Writer w = Files.newBufferedWriter(FILE)) {
					GSON.toJson(s, w);
				}
			} catch (IOException e) {
				LoggerFactory.getLogger("sprezfarview").warn("Far view: couldn't write {}", FILE, e);
			}
		}
		if (s == null) {
			s = new StreamSettings();
		}
		String on = System.getProperty("sprezfarview.stream");
		if (on != null) {
			s.stream = Boolean.parseBoolean(on);
		}
		return s;
	}

	/** The sampling threads in effect: threads if above 0, else a quarter of the processors (2 at least). */
	int threadCount() {
		return threads > 0 ? threads : Math.max(2, Runtime.getRuntime().availableProcessors() / 4);
	}
}
