package local.buildprintvoice;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

/**
 * Plans a redstone dust line between two cells: dust that climbs or drops one block per step,
 * smooth stone under every piece that has nothing to stand on, and a repeater on a straight flat
 * stretch before the signal fades out. Pure grid logic, so it can be checked without the game.
 */
final class WireRouter {
    static final String DUST = "minecraft:redstone_wire";
    static final String SUPPORT = "minecraft:smooth_stone";
    static final int DATA_VERSION = 4903;
    private static final int[][] SIDES = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
    private static final String[] SIDE_NAMES = {"north", "south", "east", "west"};

    /** What the world and the ghost builds around the line look like. */
    interface Grid {
        /** Dust, a lever or a repeater may go here. */
        boolean open(Cell cell);

        /** Something already there holds a piece up. */
        boolean holds(Cell cell);

        /** There is space for a block here, whatever is next to it; a repeater can stand where dust may not. */
        default boolean room(Cell cell) {
            return open(cell);
        }
    }

    record Cell(int x, int y, int z) {
        Cell plus(int dx, int dy, int dz) {
            return new Cell(x + dx, y + dy, z + dz);
        }

        Cell below() {
            return plus(0, -1, 0);
        }

        Cell above() {
            return plus(0, 1, 0);
        }
    }

    record Piece(Cell cell, String state) {}

    /**
     * @param pieces     blocks to build, world coordinates
     * @param dust       dust count
     * @param repeaters  repeater count
     * @param supports   support blocks added
     * @param arriving   signal strength left at the far end
     */
    record Route(List<Piece> pieces, int dust, int repeaters, int supports, int arriving) {}

    /** Why no route came back. */
    static final class NoRoute extends Exception {
        NoRoute(String message) {
            super(message);
        }
    }

    /**
     * @param from        where the signal starts; with {@code leverAtStart} a lever is placed here
     * @param to          where the signal must arrive
     * @param skipFrom    {@code from} is already a wire of the circuit: build from the next cell on
     * @param strength    signal strength of the first piece the route builds that carries it on: the
     *                    dust after the lever, or the start cell itself
     */
    static Route plan(Cell from, Cell to, boolean leverAtStart, boolean skipFrom, int strength, Grid grid)
            throws NoRoute {
        return plan(from, to, null, leverAtStart, skipFrom, strength, grid);
    }

    /**
     * @param via when not null, the level neighbour of {@code to} the wire must come in from; {@code to} then gets a
     *            repeater pointing on into what lies past it (the block a wall switch was mounted on), since dust
     *            beside a torch or another part would bend toward it instead
     */
    static Route plan(Cell from, Cell to, Cell via, boolean leverAtStart, boolean skipFrom, int strength, Grid grid)
            throws NoRoute {
        int span = Math.abs(from.x() - to.x()) + Math.abs(from.y() - to.y()) + Math.abs(from.z() - to.z());
        if (span > 96) throw new NoRoute("That is " + span + " blocks away; keep a wire under 96 blocks");
        if (via != null) grid = awayFrom(grid, to, to.plus(to.x() - via.x(), to.y() - via.y(), to.z() - via.z()));
        if (via != null && !via.equals(from) && (!grid.open(via) || !grid.holds(via.below()) && !grid.open(via.below())))
            throw new NoRoute("The wire has to come in straight from the far side, and that spot is blocked");
        List<Cell> path = search(from, via == null ? to : via, grid, 40_000);
        if (path == null) throw new NoRoute("No clear path for a wire between those spots");
        if (via != null) path.add(to);
        return build(path, leverAtStart, skipFrom, strength, grid, via != null);
    }

    /** Where a wire that stands in for a switch ends, and the cell it must come in from (null for plain dust). */
    record End(Cell to, Cell via) {}

    /**
     * @param port   the switch's spot
     * @param drives what the switch powers: a side ("north"...) for the part or block there, "down" for the block
     *               underneath, or null when plain dust in the switch's spot has to do
     * @return for a side, a repeater in the switch's spot pointing that way; for "down", a repeater beside the block
     *         underneath pointing into it, on the free side nearest {@code from}; otherwise the switch's spot itself
     */
    static End end(Cell port, String drives, Cell from, Grid grid) {
        for (int i = 0; i < 4; i++)
            if (SIDE_NAMES[i].equals(drives)) return new End(port, port.plus(-SIDES[i][0], 0, -SIDES[i][1]));
        if ("down".equals(drives)) {
            End best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int[] side : SIDES) {
                Cell beside = port.below().plus(side[0], 0, side[1]);
                Cell via = beside.plus(side[0], 0, side[1]);
                if (!grid.room(beside) || !grid.open(via)) continue;
                double d = distance(beside, from);
                if (d < bestDistance) {
                    bestDistance = d;
                    best = new End(beside, via);
                }
            }
            if (best != null) return best;
        }
        return new End(port, null);
    }

    /**
     * Dust joins dust beside it and one block up or down a step, so a wire cell with circuit dust in any of those
     * spots would join that circuit's line and leak into it.
     */
    static boolean touchesDust(Cell cell, java.util.function.Predicate<Cell> dust) {
        for (int[] side : SIDES)
            for (int dy = -1; dy <= 1; dy++)
                if (dust.test(cell.plus(side[0], dy, side[1]))) return true;
        return false;
    }

    /**
     * The block the end repeater powers would feed any wire touching it, so the wire stays off every face of it
     * apart from the end itself.
     */
    private static Grid awayFrom(Grid grid, Cell end, Cell powered) {
        return new Grid() {
            @Override
            public boolean open(Cell cell) {
                if (!cell.equals(end) && Math.abs(cell.x() - powered.x()) + Math.abs(cell.y() - powered.y())
                        + Math.abs(cell.z() - powered.z()) == 1) return false;
                return grid.open(cell);
            }

            @Override
            public boolean holds(Cell cell) {
                return grid.holds(cell);
            }

            @Override
            public boolean room(Cell cell) {
                return grid.room(cell);
            }
        };
    }

    private record Node(Cell cell, double cost, double estimate, int heading) {}

    private static List<Cell> search(Cell from, Cell to, Grid grid, int budget) {
        var open = new PriorityQueue<Node>((a, b) -> Double.compare(a.cost + a.estimate, b.cost + b.estimate));
        Map<Cell, Cell> parent = new HashMap<>();
        Map<Cell, Double> best = new HashMap<>();
        open.add(new Node(from, 0, distance(from, to), -1));
        best.put(from, 0.0);
        parent.put(from, null);
        int seen = 0;
        while (!open.isEmpty() && seen++ < budget) {
            Node node = open.poll();
            Cell cell = node.cell();
            if (node.cost() > best.getOrDefault(cell, Double.MAX_VALUE)) continue;
            if (cell.equals(to)) {
                List<Cell> path = new ArrayList<>();
                for (Cell c = to; c != null; c = parent.get(c)) path.addFirst(c);
                return path;
            }
            for (int side = 0; side < 4; side++) {
                for (int dy = -1; dy <= 1; dy++) {
                    Cell next = cell.plus(SIDES[side][0], dy, SIDES[side][1]);
                    if (!step(cell, next, dy, to, grid)) continue;
                    double cost = node.cost() + 1 + (dy != 0 ? 0.6 : 0) + (node.heading() >= 0 && node.heading() != side ? 0.4 : 0);
                    if (cost >= best.getOrDefault(next, Double.MAX_VALUE)) continue;
                    best.put(next, cost);
                    parent.put(next, cell);
                    open.add(new Node(next, cost, distance(next, to), side));
                }
            }
        }
        return null;
    }

    private static boolean step(Cell cell, Cell next, int dy, Cell goal, Grid grid) {
        if (!next.equals(goal) && !grid.open(next)) return false;
        if (!grid.holds(next.below()) && !grid.open(next.below())) return false;
        if (dy == 1) return grid.open(cell.above()) && !grid.holds(cell.above());
        if (dy == -1) {
            Cell over = next.above();
            return grid.open(over) && !grid.holds(over) && (grid.holds(cell.below()) || grid.open(cell.below()));
        }
        return true;
    }

    private static double distance(Cell a, Cell b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) * 1.6 + Math.abs(a.z() - b.z());
    }

    private static Route build(List<Cell> path, boolean leverAtStart, boolean skipFrom, int strength, Grid grid,
                               boolean repeaterAtEnd) throws NoRoute {
        int n = path.size();
        boolean[] repeater = new boolean[n];
        if (repeaterAtEnd && n >= 2) repeater[n - 1] = true;
        int first = leverAtStart || skipFrom ? 1 : 0;
        int level = strength;
        int lastReset = first;
        for (int i = first + 1; i < n; i++) {
            level--;
            if (level >= 1) continue;
            int pick = -1;
            for (int j = i; j > lastReset; j--) {
                if (j < n - 1 && flatStraight(path, j)) {
                    pick = j;
                    break;
                }
            }
            if (pick < 0) throw new NoRoute("The wire needs a straight, flat run of three every 15 blocks for a repeater");
            repeater[pick] = true;
            lastReset = pick;
            level = 16;
            i = pick;
        }
        Map<Cell, Piece> pieces = new LinkedHashMap<>();
        Set<Cell> onPath = new HashSet<>(path);
        int dust = 0;
        int repeaters = 0;
        for (int i = skipFrom ? 1 : 0; i < n; i++) {
            Cell c = path.get(i);
            String state;
            if (i == 0 && leverAtStart) {
                state = "minecraft:lever[face=floor,facing=" + heading(c, path.get(1)) + ",powered=false]";
            } else if (repeater[i]) {
                state = "minecraft:repeater[delay=1,facing=" + heading(c, path.get(i - 1))
                        + ",locked=false,powered=false]";
                repeaters++;
            } else {
                state = dustState(path, i);
                dust++;
            }
            pieces.put(c, new Piece(c, state));
        }
        int supports = 0;
        for (Cell c : new ArrayList<>(pieces.keySet())) {
            Cell under = c.below();
            if (grid.holds(under)) continue;
            if (onPath.contains(under)) throw new NoRoute("The wire would have to sit on itself");
            if (!pieces.containsKey(under)) {
                pieces.put(under, new Piece(under, SUPPORT));
                supports++;
            }
        }
        return new Route(List.copyOf(pieces.values()), dust, repeaters, supports, repeaterAtEnd ? 15 : Math.max(level, 0));
    }

    private static boolean flatStraight(List<Cell> path, int i) {
        Cell a = path.get(i - 1), b = path.get(i), c = path.get(i + 1);
        if (a.y() != b.y() || b.y() != c.y()) return false;
        return b.x() - a.x() == c.x() - b.x() && b.z() - a.z() == c.z() - b.z();
    }

    /** Compass name of the side of {@code from} that {@code to} lies on (same column ignored). */
    static String heading(Cell from, Cell to) {
        int dx = Integer.signum(to.x() - from.x()), dz = Integer.signum(to.z() - from.z());
        for (int s = 0; s < 4; s++) if (SIDES[s][0] == dx && SIDES[s][1] == dz) return SIDE_NAMES[s];
        return "north";
    }

    private static String dustState(List<Cell> path, int i) {
        Map<String, String> sides = new HashMap<>();
        Cell c = path.get(i);
        for (int k : new int[]{i - 1, i + 1}) {
            if (k < 0 || k >= path.size()) continue;
            Cell o = path.get(k);
            sides.put(heading(c, o), o.y() > c.y() ? "up" : "side");
        }
        if (sides.size() == 1) {
            String only = sides.keySet().iterator().next();
            String back = switch (only) {
                case "north" -> "south";
                case "south" -> "north";
                case "east" -> "west";
                default -> "east";
            };
            sides.put(back, "side");
        }
        return DUST + "[east=" + sides.getOrDefault("east", "none") + ",north=" + sides.getOrDefault("north", "none")
                + ",power=0,south=" + sides.getOrDefault("south", "none") + ",west=" + sides.getOrDefault("west", "none") + "]";
    }

    /** The lowest corner of the pieces, which is where the schematic's origin goes in the world. */
    static Cell corner(Route route) {
        int x = Integer.MAX_VALUE, y = Integer.MAX_VALUE, z = Integer.MAX_VALUE;
        for (Piece p : route.pieces()) {
            x = Math.min(x, p.cell().x());
            y = Math.min(y, p.cell().y());
            z = Math.min(z, p.cell().z());
        }
        return new Cell(x, y, z);
    }

    /** Writes the route as a gzipped Sponge v2 schematic, origin at {@link #corner}. */
    static void writeSchem(Route route, String name, Path file) throws IOException {
        Cell low = corner(route);
        int maxX = 0, maxY = 0, maxZ = 0;
        for (Piece p : route.pieces()) {
            maxX = Math.max(maxX, p.cell().x() - low.x());
            maxY = Math.max(maxY, p.cell().y() - low.y());
            maxZ = Math.max(maxZ, p.cell().z() - low.z());
        }
        int w = maxX + 1, h = maxY + 1, l = maxZ + 1;
        Map<String, Integer> palette = new LinkedHashMap<>();
        palette.put("minecraft:air", 0);
        int[] cells = new int[w * h * l];
        for (Piece p : route.pieces()) {
            int id = palette.computeIfAbsent(p.state(), k -> palette.size());
            Cell c = p.cell();
            cells[((c.y() - low.y()) * l + (c.z() - low.z())) * w + (c.x() - low.x())] = id;
        }
        var data = new ByteArrayOutputStream();
        for (int v : cells) {
            while ((v & ~0x7F) != 0) {
                data.write((v & 0x7F) | 0x80);
                v >>>= 7;
            }
            data.write(v);
        }
        Files.createDirectories(file.getParent());
        try (OutputStream raw = Files.newOutputStream(file);
             var out = new DataOutputStream(new GZIPOutputStream(raw))) {
            out.writeByte(10);
            out.writeUTF("");
            intTag(out, "Version", 2);
            intTag(out, "DataVersion", DATA_VERSION);
            shortTag(out, "Width", w);
            shortTag(out, "Height", h);
            shortTag(out, "Length", l);
            out.writeByte(11);
            out.writeUTF("Offset");
            out.writeInt(3);
            out.writeInt(0);
            out.writeInt(0);
            out.writeInt(0);
            intTag(out, "PaletteMax", palette.size());
            out.writeByte(10);
            out.writeUTF("Palette");
            for (var e : palette.entrySet()) intTag(out, e.getKey(), e.getValue());
            out.writeByte(0);
            byte[] bytes = data.toByteArray();
            out.writeByte(7);
            out.writeUTF("BlockData");
            out.writeInt(bytes.length);
            out.write(bytes);
            out.writeByte(9);
            out.writeUTF("BlockEntities");
            out.writeByte(10);
            out.writeInt(0);
            out.writeByte(10);
            out.writeUTF("Metadata");
            out.writeByte(8);
            out.writeUTF("Name");
            writeLongUtf(out, name);
            out.writeByte(0);
            out.writeByte(0);
        }
    }

    private static void intTag(DataOutputStream out, String name, int value) throws IOException {
        out.writeByte(3);
        out.writeUTF(name);
        out.writeInt(value);
    }

    private static void shortTag(DataOutputStream out, String name, int value) throws IOException {
        out.writeByte(2);
        out.writeUTF(name);
        out.writeShort(value);
    }

    private static void writeLongUtf(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeShort(Math.min(bytes.length, 65535));
        out.write(bytes, 0, Math.min(bytes.length, 65535));
    }
}
