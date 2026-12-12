package net.sprezmods.farview;

import java.nio.IntBuffer;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.system.MemoryUtil;

/**
 * The far view's meshes for a shader pack (DhMesh's quads), in pages of buffers of 2 million quads
 * (128 MB) each, each mesh in a run of one page (Spans), laid out as Distant Horizons' are for the
 * pack's programs (IrisFarPipeline): its position and light at attribute 0 (four unsigned shorts),
 * its colour at 1 (four bytes, as 0 to 1) and what it is at 2 (four unsigned bytes). Pages are
 * added as they fill, up to its most, and let go when empty: one buffer doubled as it filled
 * copied everything over each time, and at a gigabyte or two (a wide band, trees far out) the
 * copy and the two at once held the frame for most of a second. A run's place is its page's
 * number times the page's quads plus its place in the page. Raw GL, on the render thread, as
 * Iris's own far-terrain support draws.
 */
final class DhBuffer implements AutoCloseable {
	/** Bytes a quad takes (four vertices of 16). */
	private static final int QUAD_BYTES = DhMesh.QUAD_INTS * 4;
	/** The most quads a draw takes (the shared index buffer's): longer runs are drawn in parts. */
	private static final int DRAW_QUADS = 1 << 16;
	/** Quads a page holds. */
	static final int PAGE = 1 << 21;

	/** The most pages it may have. */
	private final int pages;
	/** Per page: its buffer's and its vertex array's GL names (0 while the page isn't there). */
	private final int[] vbo, vao;
	/** Per page: its free room, in quads (null while the page isn't there). */
	private final Spans[] room;
	/** Per page: the quads held in it. */
	private final long[] pageHeld;
	/** The index buffer all pages' vertex arrays share (its GL name): DRAW_QUADS quads' triangles. */
	private final int ibo;
	/** Whether every page being full has been logged (it is said once). */
	private boolean full;
	/** The page whose vertex array is bound for draws, or -1. */
	private int bound = -1;
	/** Quads held, all pages. */
	long held;

	/** Room for {@code most} quads at most. */
	DhBuffer(int most) {
		pages = Math.max(1, net.minecraft.util.Mth.positiveCeilDiv(most, PAGE));
		vbo = new int[pages];
		vao = new int[pages];
		room = new Spans[pages];
		pageHeld = new long[pages];
		IntBuffer indices = MemoryUtil.memAllocInt(6 * DRAW_QUADS);
		try {
			for (int q = 0; q < DRAW_QUADS; q++) {
				int v = 4 * q;
				indices.put(v).put(v + 1).put(v + 2).put(v + 2).put(v + 3).put(v);
			}
			indices.flip();
			ibo = GL15C.glGenBuffers();
			GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, ibo);
			GL15C.glBufferData(GL15C.GL_ELEMENT_ARRAY_BUFFER, indices, GL15C.GL_STATIC_DRAW);
			GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, 0);
		} finally {
			MemoryUtil.memFree(indices);
		}
		open(0);
	}

	/** Page p made: its buffer, and its vertex array over it and the shared indices. */
	private void open(int p) {
		vbo[p] = GL15C.glGenBuffers();
		GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo[p]);
		GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, (long) PAGE * QUAD_BYTES, GL15C.GL_DYNAMIC_DRAW);
		vao[p] = GL30C.glGenVertexArrays();
		GL30C.glBindVertexArray(vao[p]);
		GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, ibo);
		GL20C.glEnableVertexAttribArray(0);
		GL30C.glVertexAttribIPointer(0, 4, GL11C.GL_UNSIGNED_SHORT, 16, 0L);
		GL20C.glEnableVertexAttribArray(1);
		GL20C.glVertexAttribPointer(1, 4, GL11C.GL_UNSIGNED_BYTE, true, 16, 8L);
		GL20C.glEnableVertexAttribArray(2);
		GL30C.glVertexAttribIPointer(2, 4, GL11C.GL_UNSIGNED_BYTE, 16, 12L);
		GL30C.glBindVertexArray(0);
		GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
		room[p] = new Spans(PAGE);
		pageHeld[p] = 0;
		bound = -1;
	}

	/** Page p let go (it holds nothing). */
	private void shut(int p) {
		GL15C.glDeleteBuffers(vbo[p]);
		GL30C.glDeleteVertexArrays(vao[p]);
		vbo[p] = 0;
		vao[p] = 0;
		room[p] = null;
		bound = -1;
	}

	/** Puts {@code quads} quads of {@code data} (from quad {@code from}) in room of their own: the first quad's place, or -1 if there is none. */
	int put(int[] data, int from, int quads) {
		if (quads <= 0 || quads > PAGE) {
			return -1;
		}
		int p = 0, start = -1;
		for (; p < pages && start < 0; p++) {
			if (room[p] != null) {
				start = room[p].take(quads);
			}
		}
		p--;
		if (start < 0) {
			// A page more, where one was let go or past the last.
			for (p = 0; p < pages && room[p] != null; p++) {
			}
			if (p == pages) {
				if (!full) {
					full = true;
					org.slf4j.LoggerFactory.getLogger("sprezfarview").warn("Far view: the shader meshes' buffers are full ({} quads)", (long) pages * PAGE);
				}
				return -1;
			}
			open(p);
			start = room[p].take(quads);
		}
		IntBuffer b = MemoryUtil.memAllocInt(quads * DhMesh.QUAD_INTS);
		try {
			b.put(data, from * DhMesh.QUAD_INTS, quads * DhMesh.QUAD_INTS).flip();
			GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, vbo[p]);
			GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, (long) start * QUAD_BYTES, b);
			GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, 0);
		} finally {
			MemoryUtil.memFree(b);
		}
		held += quads;
		pageHeld[p] += quads;
		return p * PAGE + start;
	}

	/**
	 * Lets go the run of quads at place start, as put gave it (nothing for a place under 0, or no
	 * quads): its page too, once that holds nothing, unless it is the first.
	 */
	void free(int start, int quads) {
		if (start >= 0 && quads > 0) {
			int p = start / PAGE;
			room[p].give(start % PAGE, quads);
			held -= quads;
			pageHeld[p] -= quads;
			if (pageHeld[p] == 0 && p > 0) {
				shut(p);
			}
		}
	}

	/** Ready for draws (each binds its page's vertex array as it needs). */
	void bind() {
		bound = -1;
	}

	/** After the draws: no vertex array left bound. */
	void unbind() {
		GL30C.glBindVertexArray(0);
		bound = -1;
	}

	/** Draws the quads from place start, quads of them (all in one page). */
	void draw(int start, int quads) {
		int p = start / PAGE, first = start % PAGE;
		if (p != bound) {
			GL30C.glBindVertexArray(vao[p]);
			bound = p;
		}
		for (int done = 0; done < quads; done += DRAW_QUADS) {
			int n = Math.min(DRAW_QUADS, quads - done);
			GL32C.glDrawElementsBaseVertex(GL11C.GL_TRIANGLES, 6 * n, GL11C.GL_UNSIGNED_INT, 0L, 4 * (first + done));
		}
	}

	/** Bytes the pages in use take. */
	long bytes() {
		long n = 0;
		for (Spans r : room) {
			n += r == null ? 0 : (long) PAGE * QUAD_BYTES;
		}
		return n;
	}

	@Override
	public void close() {
		for (int p = 0; p < pages; p++) {
			if (room[p] != null) {
				shut(p);
			}
		}
		GL15C.glDeleteBuffers(ibo);
	}
}
