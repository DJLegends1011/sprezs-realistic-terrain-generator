package net.sprezmods.farview;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import org.lwjgl.system.MemoryUtil;

/**
 * The far view's meshes for a shader pack with Iris 1.12 on (DhMesh's quads), in the game's GPU
 * buffers, pages of 2 million quads (128 MB) each, as DhBuffer keeps them in OpenGL's for Iris
 * before 1.12: each mesh in a run of one page (Spans), pages added as they fill, up to its most,
 * and let go when empty. Its quads are laid out as DhBuffer's (four vertices of 16 bytes:
 * position and light, colour, what it is), which the pack's programs take as Iris 1.12 has them
 * (IrisFarProgram12). Iris 1.12 draws through the game's GPU layer, so a pass's draws aren't made
 * here: each is kept (draws), with its mesh's offset, for IrisFarPipeline12 to make in Iris's render
 * pass. On the render thread.
 */
final class DhPages implements DhStore {
	/** Bytes a quad takes (four vertices of 16). */
	static final int QUAD_BYTES = DhMesh.QUAD_INTS * 4;

	/**
	 * A draw kept for the pass: quads quads of a page from its quad first, from the mesh's origin
	 * (x, y, z) from the camera (blocks).
	 */
	record Draw(GpuBuffer page, int first, int quads, float x, float y, float z) {
	}

	/** The most pages it may have. */
	private final int pages;
	/** Per page: its buffer (null while the page isn't there). */
	private final GpuBuffer[] page;
	/** Per page: its free room, in quads (null while the page isn't there). */
	private final Spans[] room;
	/** Per page: the quads held in it. */
	private final long[] pageHeld;
	/** The pass's draws, in order. */
	private final List<Draw> draws = new ArrayList<>();
	/** The model offset of the draws being kept. */
	private float x, y, z;
	/** Whether every page being full has been logged (it is said once). */
	private boolean full;
	/** Quads held, all pages. */
	private long held;

	/** Room for {@code most} quads at most. */
	DhPages(int most) {
		pages = Math.max(1, Math.ceilDiv(most, PAGE));
		page = new GpuBuffer[pages];
		room = new Spans[pages];
		pageHeld = new long[pages];
		open(0);
	}

	/** Page p made. */
	private void open(int p) {
		int n = p;
		page[p] = RenderSystem.getDevice().createBuffer(() -> "Far view shader meshes " + n, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, (long) PAGE * QUAD_BYTES);
		room[p] = new Spans(PAGE);
		pageHeld[p] = 0;
	}

	/** Page p let go (it holds nothing). */
	private void shut(int p) {
		page[p].close();
		page[p] = null;
		room[p] = null;
	}

	@Override
	public int put(int[] data, int from, int quads) {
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
		ByteBuffer b = MemoryUtil.memAlloc(quads * QUAD_BYTES);
		try {
			b.asIntBuffer().put(data, from * DhMesh.QUAD_INTS, quads * DhMesh.QUAD_INTS);
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(page[p].slice((long) start * QUAD_BYTES, (long) quads * QUAD_BYTES), b);
		} finally {
			MemoryUtil.memFree(b);
		}
		held += quads;
		pageHeld[p] += quads;
		return p * PAGE + start;
	}

	@Override
	public void free(int start, int quads) {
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

	@Override
	public long held() {
		return held;
	}

	@Override
	public long bytes() {
		long n = 0;
		for (Spans r : room) {
			n += r == null ? 0 : (long) PAGE * QUAD_BYTES;
		}
		return n;
	}

	/** The pass's draws begin (the uniform isn't used: each draw keeps its offset). */
	@Override
	public void begin(int offsetUniform) {
		draws.clear();
	}

	@Override
	public void offset(float x, float y, float z) {
		this.x = x;
		this.y = y;
		this.z = z;
	}

	/** Keeps the draw, in parts of DRAW_QUADS at most. */
	@Override
	public void draw(int start, int quads) {
		int p = start / PAGE, first = start % PAGE;
		for (int done = 0; done < quads; done += DRAW_QUADS) {
			int n = Math.min(DRAW_QUADS, quads - done);
			draws.add(new Draw(page[p], first + done, n, x, y, z));
		}
	}

	@Override
	public void end() {
	}

	/** The draws kept since the pass began, in order. */
	List<Draw> draws() {
		return draws;
	}

	@Override
	public void close() {
		draws.clear();
		for (int p = 0; p < pages; p++) {
			if (room[p] != null) {
				shut(p);
			}
		}
	}
}
