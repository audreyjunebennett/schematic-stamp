package local.buildprintvoice;

import java.io.DataInputStream;
import java.nio.file.Files;
import java.util.zip.GZIPInputStream;

final class WireRouterChecks {
    /** Flat ground at y = 0; everything above is open, except the listed walls. */
    private static WireRouter.Grid ground(java.util.Set<WireRouter.Cell> walls) {
        return new WireRouter.Grid() {
            @Override
            public boolean open(WireRouter.Cell c) {
                return c.y() >= 1 && !walls.contains(c);
            }

            @Override
            public boolean holds(WireRouter.Cell c) {
                return c.y() == 0 || walls.contains(c);
            }
        };
    }

    static void run() throws Exception {
        var flat = WireRouter.plan(new WireRouter.Cell(0, 1, 0), new WireRouter.Cell(20, 1, 0), true, false, 15,
                ground(java.util.Set.of()));
        expect(flat.repeaters() == 1, "a 20-long line needs one repeater, got " + flat.repeaters());
        expect(flat.dust() == 19, "lever + 19 dust + 1 repeater on 21 cells, got dust " + flat.dust());
        expect(flat.supports() == 0, "flat ground needs no supports");
        expect(flat.arriving() >= 1, "signal must arrive");
        expect(flat.pieces().getFirst().state().startsWith("minecraft:lever[face=floor,facing=east"), "lever faces the line");
        var rep = flat.pieces().stream().filter(p -> p.state().contains("repeater")).findFirst().orElseThrow();
        expect(rep.state().contains("facing=west"), "repeater takes its input from the lever side: " + rep.state());

        var short_ = WireRouter.plan(new WireRouter.Cell(0, 1, 0), new WireRouter.Cell(10, 1, 0), true, false, 15,
                ground(java.util.Set.of()));
        expect(short_.repeaters() == 0, "a 10-long line needs no repeater");

        var up = WireRouter.plan(new WireRouter.Cell(0, 1, 0), new WireRouter.Cell(6, 4, 0), false, false, 15,
                ground(java.util.Set.of()));
        expect(up.supports() >= 3, "climbing three blocks over open ground needs supports, got " + up.supports());
        expect(up.pieces().stream().anyMatch(p -> p.state().contains("=up")), "climbing dust draws an up side");

        var wall = new java.util.HashSet<WireRouter.Cell>();
        for (int z = -3; z <= 3; z++) for (int y = 1; y <= 3; y++) wall.add(new WireRouter.Cell(5, y, z));
        var around = WireRouter.plan(new WireRouter.Cell(0, 1, 0), new WireRouter.Cell(10, 1, 0), true, false, 15,
                ground(wall));
        expect(around.pieces().stream().noneMatch(p -> wall.contains(p.cell())), "the wire goes around or over the wall");

        var grid = ground(java.util.Set.of());
        var sw = new WireRouter.Cell(10, 1, 0);
        var east = WireRouter.end(sw, "east", new WireRouter.Cell(0, 1, 0), grid);
        expect(east.to().equals(sw) && east.via().equals(new WireRouter.Cell(9, 1, 0)), "a switch driving east is reached from the west");
        var toEast = WireRouter.plan(new WireRouter.Cell(0, 1, 5), east.to(), east.via(), true, false, 15, grid);
        var last = toEast.pieces().stream().filter(p -> p.cell().equals(sw)).findFirst().orElseThrow();
        expect(last.state().startsWith("minecraft:repeater[delay=1,facing=west"), "the end is a repeater fed from the west: " + last.state());
        expect(toEast.arriving() == 15, "a repeater end delivers full strength");
        var powered = new WireRouter.Cell(11, 1, 0);
        expect(toEast.pieces().stream().noneMatch(p -> !p.cell().equals(sw) && Math.abs(p.cell().x() - powered.x())
                + Math.abs(p.cell().y() - powered.y()) + Math.abs(p.cell().z() - powered.z()) == 1),
                "the wire stays off the block the end repeater powers");
        var down = WireRouter.end(new WireRouter.Cell(10, 2, 0), "down", new WireRouter.Cell(0, 1, 0), grid);
        expect(down.to().equals(new WireRouter.Cell(9, 1, 0)) && down.via().equals(new WireRouter.Cell(8, 1, 0)),
                "a floor switch driving the block below is replaced by a repeater beside that block: " + down);
        var plain = WireRouter.end(sw, null, new WireRouter.Cell(0, 1, 0), grid);
        expect(plain.via() == null && plain.to().equals(sw), "a switch feeding several parts is replaced by dust in its spot");
        var circuitDust = java.util.Set.of(new WireRouter.Cell(3, 0, 3));
        expect(WireRouter.touchesDust(new WireRouter.Cell(4, 1, 3), circuitDust::contains), "dust one step down beside a wire joins it");
        expect(!WireRouter.touchesDust(new WireRouter.Cell(4, 1, 4), circuitDust::contains), "dust only diagonal on the level does not join");

        try {
            WireRouter.plan(new WireRouter.Cell(0, 1, 0), new WireRouter.Cell(200, 1, 0), true, false, 15,
                    ground(java.util.Set.of()));
            throw new AssertionError("a 200-block wire should be refused");
        } catch (WireRouter.NoRoute expected) {
            // refused as it should be
        }

        var file = Files.createTempFile("wire", ".schem");
        WireRouter.writeSchem(flat, "Wire A", file);
        try (var in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            expect(in.readByte() == 10 && in.readUTF().isEmpty(), "schem starts with an unnamed compound");
        }
        Files.delete(file);
        expect(WireRouter.corner(flat).equals(new WireRouter.Cell(0, 1, 0)), "corner is the lowest piece");
    }

    private static void expect(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
