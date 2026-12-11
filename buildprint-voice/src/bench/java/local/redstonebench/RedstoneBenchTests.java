package local.redstonebench;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;

/**
 * Runs the tests stored in each redstone stamp's {@code circuit.tests} against the real game.
 * Every circuit is placed at its own spot and all of them tick side by side.
 */
public final class RedstoneBenchTests {
	private static final int SPACING = 48;
	private static final int COLUMNS = 6;

	@GameTest(maxTicks = 12000)
	public void library(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		Path library = Path.of(System.getProperty("redstonebench.library", "../library/redstone"));
		Path report = Path.of(System.getProperty("redstonebench.report", "report.json"));
		String only = System.getProperty("redstonebench.only", "");
		List<CircuitRun> runs = new ArrayList<>();
		List<Map<String, Object>> skipped = new ArrayList<>();
		BlockPos base = helper.absolutePos(BlockPos.ZERO).offset(SPACING, 4, SPACING);
		try (Stream<Path> dirs = Files.list(library)) {
			for (Path dir : dirs.sorted().toList()) {
				Path stamp = dir.resolve("stamp.json");
				Path schem = dir.resolve("schematic.schem");
				if (!Files.isRegularFile(stamp) || !Files.isRegularFile(schem)) continue;
				String id = dir.getFileName().toString();
				if (!only.isEmpty() && !List.of(only.split(",")).contains(id)) continue;
				JsonObject json = JsonParser.parseString(Files.readString(stamp, StandardCharsets.UTF_8)).getAsJsonObject();
				JsonObject circuit = json.has("circuit") ? json.getAsJsonObject("circuit") : null;
				if (circuit == null || !circuit.has("tests") || circuit.getAsJsonArray("tests").isEmpty()) {
					skipped.add(Map.of("id", id, "reason", "no tests"));
					continue;
				}
				int index = runs.size();
				BlockPos origin = base.offset((index % COLUMNS) * SPACING, 0, (index / COLUMNS) * SPACING);
				try {
					Schem placed = Schem.read(schem);
					placed.forceChunks(level, origin);
					placed.floor(level, origin);
					placed.place(level, origin);
					runs.add(new CircuitRun(id, level, origin, new int[]{placed.width, placed.height, placed.length}, circuit));
				} catch (Exception e) {
					skipped.add(Map.of("id", id, "reason", "could not place: " + e));
				}
			}
		} catch (IOException e) {
			helper.fail("Could not read the library at " + library + ": " + e);
			return;
		}
		for (CircuitRun run : runs) run.settle();
		boolean[] finished = {false};
		helper.onEachTick(() -> {
			if (finished[0]) return;
			boolean busy = false;
			for (CircuitRun run : runs) busy |= run.tick();
			if (busy) return;
			finished[0] = true;
			List<String> failed = runs.stream().filter(r -> !r.passed()).map(CircuitRun::id).toList();
			writeReport(report, runs, skipped);
			System.out.println("[redstone-bench] " + (runs.size() - failed.size()) + "/" + runs.size() + " circuits passed" + (failed.isEmpty() ? "" : "; failed: " + String.join(", ", failed)));
			for (CircuitRun run : runs) for (String line : run.summary()) System.out.println("[redstone-bench] " + line);
			if (failed.isEmpty()) helper.succeed();
			else helper.fail(failed.size() + " circuits failed: " + String.join(", ", failed));
		});
	}

	private static void writeReport(Path file, List<CircuitRun> runs, List<Map<String, Object>> skipped) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("passed", runs.stream().filter(CircuitRun::passed).count());
		out.put("failed", runs.stream().filter(r -> !r.passed()).count());
		out.put("circuits", runs.stream().map(CircuitRun::report).toList());
		out.put("skipped", skipped);
		Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
		try {
			Files.createDirectories(file.toAbsolutePath().getParent());
			Files.writeString(file, gson.toJson(out), StandardCharsets.UTF_8);
		} catch (IOException e) {
			System.out.println("[redstone-bench] could not write report: " + e);
		}
	}
}
