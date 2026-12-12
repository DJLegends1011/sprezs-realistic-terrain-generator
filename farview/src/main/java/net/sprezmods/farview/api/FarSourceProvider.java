package net.sprezmods.farview.api;

import net.minecraft.server.level.ServerLevel;

/**
 * A mod's far ground for the worlds it makes. The far view draws a level from the first provider
 * that claims it, else (in a world the game makes with its own noise) from that noise, else not at
 * all. On a server that streams the far land, the server asks it (the players' far views draw what
 * the server sends), so a mod's generator may stay on the server.
 * <p>
 * A mod names its provider, a public class with a public constructor that takes nothing, to its
 * loader. On Fabric, as the entrypoint {@code sprezfarview} in its fabric.mod.json:
 * <pre>
 * "entrypoints": { "sprezfarview": ["com.example.MyFarSource"] }
 * </pre>
 * On NeoForge, as a service (Java's ServiceLoader): its jar holds the file
 * {@code META-INF/services/net.sprezmods.farview.api.FarSourceProvider}, a line of which is the
 * class's name:
 * <pre>
 * com.example.MyFarSource
 * </pre>
 * The providers are made once, the first time the far view looks for a level's far ground. One
 * whose {@link #sourceFor} throws (a RuntimeException, or a LinkageError: a class it needs isn't
 * there) is logged and dropped: the providers after it are still asked, and it isn't asked again
 * while the game runs.
 */
@FunctionalInterface
public interface FarSourceProvider {
	/**
	 * The far ground of level (singleplayer's overworld, or a streaming server's), or null if this
	 * mod doesn't make it. Asked often (each frame while a shader pack is on), so quickly: a source
	 * should do its work when first asked for ground. Asked on the client's thread in singleplayer,
	 * and on the server's thread by a server that streams (a singleplayer world's own server too,
	 * if it is set to stream).
	 */
	FarSource sourceFor(ServerLevel level);
}
