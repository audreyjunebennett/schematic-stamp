package local.buildprintvoice;

import com.google.gson.Gson;
import net.minecraft.core.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

record RedstoneComponent(String title, String family, String source, String revision, String status,
                         String dimensions, String materials, List<Port> ports, List<String> signals,
                         List<String> setup) {
    /**
     * A connection point. {@code join} says how a wire meets it: "replace" (the wire takes this
     * block's spot), "extend" (the wire carries on from this block), "beside" (a wire powers it
     * from the side) or "none" (not a redstone joint, such as a chest that is filled by hand).
     */
    /**
     * @param attach for a switch, the side of the block it is mounted on ("down" for the floor)
     * @param drives for a switch, what it really powers (see {@link WireRouter#end}); a wire standing in for it
     *               ends in a repeater pointing there, so the circuit gets full strength
     */
    record Port(String name, String kind, int x, int y, int z, String facing, String block, String description,
                String join, String attach, String drives) {
        BlockPos position() { return new BlockPos(x, y, z); }
        boolean input() { return kind.equals("input"); }

        String joining() {
            if (join != null) return join;
            if (block == null) return "replace";
            return switch (block) {
                case "redstone_wire" -> "extend";
                case "piston", "sticky_piston" -> "beside";
                case "lever", "stone_button", "stone_pressure_plate", "redstone_lamp" -> "replace";
                default -> "none";
            };
        }

        String label() {
            String what = block == null ? kind : block.replace('_', ' ');
            return name + " (" + kind + ", " + what + ")";
        }
    }

    private static final Gson JSON = new Gson();

    static RedstoneComponent read(Path path) throws IOException {
        if (!Files.isRegularFile(path)) return null;
        try (var reader = Files.newBufferedReader(path)) {
            return JSON.fromJson(reader, RedstoneComponent.class);
        }
    }

    String description() {
        String text = title + " · " + dimensions + "\n" + materials + "\n" + status + "\n" + source;
        return safeSetup().isEmpty() ? text : text + "\nSet up:\n- " + String.join("\n- ", safeSetup());
    }

    /** What a player must load or place before the circuit works, such as a full dispenser or a tuned lectern. */
    List<String> safeSetup() {
        return setup == null ? List.of() : setup;
    }

    List<Port> safePorts() {
        return ports == null ? List.of() : ports;
    }

    List<String> safeSignals() {
        return signals == null ? List.of() : signals;
    }

    /**
     * The port a spoken name picks: a port name such as "a" or "p1", or "input"/"output" when the
     * component has only one of that kind. Returns null when nothing or more than one matches.
     */
    Port port(String spoken) {
        String want = spoken.toLowerCase(Locale.ROOT);
        for (Port p : safePorts()) if (p.name().toLowerCase(Locale.ROOT).equals(want)) return p;
        if (want.equals("input") || want.equals("output")) {
            var kind = safePorts().stream().filter(p -> p.kind().equals(want)).toList();
            if (kind.size() == 1) return kind.getFirst();
        }
        return null;
    }

    String portNames(String kind) {
        return String.join(", ", safePorts().stream()
                .filter(p -> kind == null || p.kind().equals(kind)).map(Port::name).toList());
    }
}
