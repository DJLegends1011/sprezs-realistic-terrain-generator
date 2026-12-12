package dev.terraintool.world;

import java.nio.ByteBuffer;

/**
 * The terrain generator's functions through Java's native interface: crates/mc-native/src/jni.rs
 * exports these from the same library main calls through the foreign function API (Java 21's is a
 * preview, Java 17 has none). A world is a {@code long}; buffers are direct and in native order;
 * strings come back as UTF-8. {@link Native} wraps each in a method of the same name, which says
 * what it does.
 */
final class NativeJni {
	private NativeJni() {
	}

	static native int apiVersion();

	static native long open(byte[] json, long seed, int minY, int height);

	static native void close(long g);

	static native int stateCount();

	static native byte[] stateString(int i);

	static native int biomeCount();

	static native byte[] biomeName(int i);

	static native byte[] builtinWorld();

	static native byte[] lastError();

	static native byte[] structureKinds();

	static native byte[] describe(long g, int x, int z);

	static native byte[] fauna(long g, int x, int z);

	static native byte[] marks(long g, int cx, int cz);

	static native byte[] sites(long g, int x, int z, int r);

	static native int chunk(long g, int cx, int cz, ByteBuffer states, ByteBuffer biomes);

	static native int biomes(long g, int cx, int cz, ByteBuffer biomes);

	static native int biomes3d(long g, int cx, int cz, ByteBuffer out);

	static native int ground(long g, int x, int z, int[] water);

	static native int spawn(long g, int[] out);

	static native int layout(long g, float x0, float z0, float x1, float z1, int limit, int[] out);

	static native int partners(long g, int i, int j, int[] out);

	static native int previewCell(long g, int i, int j, int w, ByteBuffer rgba);

	static native int previewRecipe(long g, int k, int seed, int w, ByteBuffer rgba, int[] size);

	static native int prepare(long g, int x, int z, int r, int most);

	static native int travel(long g, float[] out);

	static native int lod(long g, int x0, int z0, int n, int stride, ByteBuffer out, ByteBuffer runs);

	static native int trees(long g, int x0, int z0, int n, int stride, ByteBuffer out);
}
