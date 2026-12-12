package net.sprezmods.farview;

/**
 * Where DhMeshes keeps the far view's quads for a shader pack, and how it draws them: DhBuffer
 * (OpenGL's own buffers, drawn as asked) for Iris before 1.12, DhPages (the game's GPU buffers, the
 * draws kept for IrisFarPipeline12 to make) for Iris 1.12 on. A run's place is its page's number
 * times the page's quads plus its place in the page. On the render thread.
 */
interface DhStore extends AutoCloseable {
	/** Quads a page holds. */
	int PAGE = 1 << 21;
	/** The most quads a draw takes: longer runs are drawn in parts. */
	int DRAW_QUADS = 1 << 16;

	/** Puts {@code quads} quads of {@code data} (from quad {@code from}) in room of their own: the first quad's place, or -1 if there is none. */
	int put(int[] data, int from, int quads);

	/**
	 * Lets go the run of quads at place start, as put gave it (nothing for a place under 0, or no
	 * quads): its page too, once that holds nothing, unless it is the first.
	 */
	void free(int start, int quads);

	/** Quads held, all pages. */
	long held();

	/** Bytes the pages in use take. */
	long bytes();

	/**
	 * A pass's draws begin: each mesh's model offset goes to the program's uniform at location
	 * offsetUniform as it is set (DhBuffer), or is kept with each draw (DhPages: -1).
	 */
	void begin(int offsetUniform);

	/** The model offset of the draws after it: the mesh's origin from the camera (blocks). */
	void offset(float x, float y, float z);

	/** Draws the quads from place start, quads of them (all in one page). */
	void draw(int start, int quads);

	/** The pass's draws are over. */
	void end();

	@Override
	void close();
}
