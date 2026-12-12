package dev.terraintool.block;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/**
 * A branch's diagonal reach: none, a half arm from the stem to the middle of one of the
 * block's twelve edges (toward a neighbour diagonally across that edge), or a rod straight
 * through between two opposite edges. Branches running at 45° are chains of rods, smooth
 * instead of stepping from face to face.
 */
public enum Diagonal implements StringRepresentable {
	NONE("none", null, null),
	// The half arms, each named by the two faces whose shared edge it reaches to.
	NORTH_UP("nu", Direction.NORTH, Direction.UP),
	NORTH_DOWN("nd", Direction.NORTH, Direction.DOWN),
	SOUTH_UP("su", Direction.SOUTH, Direction.UP),
	SOUTH_DOWN("sd", Direction.SOUTH, Direction.DOWN),
	EAST_UP("eu", Direction.EAST, Direction.UP),
	EAST_DOWN("ed", Direction.EAST, Direction.DOWN),
	WEST_UP("wu", Direction.WEST, Direction.UP),
	WEST_DOWN("wd", Direction.WEST, Direction.DOWN),
	NORTH_EAST("ne", Direction.NORTH, Direction.EAST),
	NORTH_WEST("nw", Direction.NORTH, Direction.WEST),
	SOUTH_EAST("se", Direction.SOUTH, Direction.EAST),
	SOUTH_WEST("sw", Direction.SOUTH, Direction.WEST),
	// The rods, each named by its two halves: NU_SD runs from the north-up edge to the south-down one.
	NU_SD("nu_sd", null, null),
	ND_SU("nd_su", null, null),
	EU_WD("eu_wd", null, null),
	ED_WU("ed_wu", null, null),
	NE_SW("ne_sw", null, null),
	NW_SE("nw_se", null, null);

	/** Its name in block states ("nu", "nu_sd"). */
	private final String name;
	/** A half arm's two faces: it reaches to the middle of the edge they share. Null for none and for rods. */
	private final Direction a, b;

	/** {@code name} as block states spell it; {@code a} and {@code b} a half arm's two faces, else null. */
	Diagonal(String name, Direction a, Direction b) {
		this.name = name;
		this.a = a;
		this.b = b;
	}

	@Override
	public String getSerializedName() {
		return name;
	}

	/** The half arms this reaches with: none, one, or the two of a rod. */
	public Diagonal[] halves() {
		return switch (this) {
			case NONE -> new Diagonal[0];
			case NU_SD -> new Diagonal[] { NORTH_UP, SOUTH_DOWN };
			case ND_SU -> new Diagonal[] { NORTH_DOWN, SOUTH_UP };
			case EU_WD -> new Diagonal[] { EAST_UP, WEST_DOWN };
			case ED_WU -> new Diagonal[] { EAST_DOWN, WEST_UP };
			case NE_SW -> new Diagonal[] { NORTH_EAST, SOUTH_WEST };
			case NW_SE -> new Diagonal[] { NORTH_WEST, SOUTH_EAST };
			default -> new Diagonal[] { this };
		};
	}

	/** Unit-ish step (x, y, z) toward the neighbour across this half arm's edge. */
	public int[] step() {
		return new int[] { a.getStepX() + b.getStepX(), a.getStepY() + b.getStepY(), a.getStepZ() + b.getStepZ() };
	}

	/** The half arm between two faces, given in either order; none if they share no edge. */
	private static Diagonal half(Direction p, Direction q) {
		for (Diagonal d : values()) {
			if (d.a != null && ((d.a == p && d.b == q) || (d.a == q && d.b == p))) {
				return d;
			}
		}
		return NONE;
	}

	/** The value made of these halves (none, one, or two opposite ones), or none. */
	private static Diagonal of(Diagonal[] halves) {
		if (halves.length == 0) {
			return NONE;
		}
		if (halves.length == 1) {
			return halves[0];
		}
		for (Diagonal d : values()) {
			Diagonal[] h = d.halves();
			if (h.length == 2 && ((h[0] == halves[0] && h[1] == halves[1]) || (h[0] == halves[1] && h[1] == halves[0]))) {
				return d;
			}
		}
		return NONE;
	}

	/** This reach with every face of its halves changed by {@code f} (a rotation or a mirroring). */
	private Diagonal map(java.util.function.UnaryOperator<Direction> f) {
		Diagonal[] h = halves();
		Diagonal[] out = new Diagonal[h.length];
		for (int i = 0; i < h.length; i++) {
			out[i] = half(f.apply(h[i].a), f.apply(h[i].b));
		}
		return of(out);
	}

	/** This reach as it is after the block is turned about the vertical (a tree placed turned). */
	public Diagonal rotate(Rotation rotation) {
		return map(rotation::rotate);
	}

	/** This reach as it is after the block is mirrored (north for south, or east for west). */
	public Diagonal mirror(Mirror mirror) {
		return map(mirror::mirror);
	}
}
