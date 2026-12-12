package dev.terraintool.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import dev.terraintool.block.SmoothGround;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The client's settings, in config/terraintool-client.properties (written with defaults if missing). */
final class ClientConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("terraintool");

	private ClientConfig() {
	}

	/**
	 * Reads the settings and puts them where they are used ({@code smoothGround} in
	 * {@link SmoothGround#enabled}); a file that is missing or can't be read gives the defaults,
	 * and a missing one is written. Called once, as the client starts.
	 */
	static void load() {
		Path file = dev.terraintool.platform.Platform.get().configDir().resolve("terraintool-client.properties");
		Properties p = new Properties();
		if (Files.exists(file)) {
			try (Reader r = Files.newBufferedReader(file)) {
				p.load(r);
			} catch (IOException e) {
				LOGGER.warn("Couldn't read {}: {}", file, e.getMessage());
			}
		}
		SmoothGround.enabled = Boolean.parseBoolean(p.getProperty("smoothGround", "true"));
		if (!Files.exists(file)) {
			p.setProperty("smoothGround", Boolean.toString(SmoothGround.enabled));
			try (Writer w = Files.newBufferedWriter(file)) {
				p.store(w, "SRTG client settings\n"
						+ "smoothGround: draw the ground's layer blocks as one smooth surface (true) or as 1/8-block steps (false)");
			} catch (IOException e) {
				LOGGER.warn("Couldn't write {}: {}", file, e.getMessage());
			}
		}
	}
}
