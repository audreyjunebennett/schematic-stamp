package local.buildprintvoice;

import com.buildprint.api.BuildprintPlacements;
import com.buildprint.client.gui.PasteScreen;
import com.buildprint.client.paste.PasteService;
import com.buildprint.schematic.SchematicManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;

final class CreativeSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("BuildPrint Voice smoke");
    private final VoiceClient bridge;
    private final MemoryLab memoryLab;
    private final PlacementBatchSmoke placementBatch;
    private final RedstoneSmoke redstone;
    private final GateSmoke gates;
    private final PersonalLibrarySmoke personalLibrary;
    private int stage;
    private int ticks;
    private int id;
    private BlockPos origin;
    private BlockPos moved;
    private BlockPos changed;
    private String expected;
    private int captureTick;
    private int worldReadyTick;
    private final boolean grounded = Boolean.getBoolean("buildprintvoice.grounded");
    private BlockPos stance;
    private final boolean catalogSmoke = Boolean.getBoolean("buildprintvoice.catalogSmoke");
    private final boolean targetSmoke = Boolean.getBoolean("buildprintvoice.targetSmoke");
    private final boolean speechFixtures = Boolean.getBoolean("buildprintvoice.speechFixtures");
    private java.util.concurrent.CompletableFuture<java.util.Map<String, String>> transcripts;
    private final boolean capture = Boolean.getBoolean("buildprintvoice.capture");

    private void screenshot(Minecraft client, String name) {
        if (grounded) assertGrounded(client);
        Screenshot.grab(client.gameDirectory, (speechFixtures ? name.replace("-clean", "-local-voice") : grounded ? name.replace("-clean", "-grounded") : name) + ".png", client.gameRenderer.mainRenderTarget(), 1,
                message -> LOG.info("Screenshot: {}", message.getString()));
    }


    CreativeSmoke(VoiceClient bridge) {
        this.bridge = bridge;
        memoryLab = System.getProperty("buildprintvoice.memoryLab") == null ? null : new MemoryLab(bridge);
        placementBatch = Boolean.getBoolean("buildprintvoice.placementBatch") ? new PlacementBatchSmoke(bridge) : null;
        redstone = Boolean.getBoolean("buildprintvoice.redstoneSmoke") ? new RedstoneSmoke(bridge) : null;
        gates = Boolean.getBoolean("buildprintvoice.gateSmoke") ? new GateSmoke(bridge) : null;
        personalLibrary = Boolean.getBoolean("buildprintvoice.personalSmoke") ? new PersonalLibrarySmoke(bridge) : null;
    }

    void tick(Minecraft client) {
        if (stage < 0) return;
        try {
            int timeout = memoryLab != null || Boolean.getBoolean("buildprintvoice.fullRedstoneSmoke") ? 8000 : 3600;
            if (++ticks > timeout) throw new IllegalStateException("Timed out at stage " + stage);
            if (stage == 0 && ticks > 80 && client.gui.overlay() == null && client.level == null) {
                LOG.info("Starting creative smoke from {}", client.gui.screen());
                CreateWorldScreen.openFresh(client, () -> client.gui.setScreen(new TitleScreen()));
                stage++;
            } else if (stage == 1 && client.gui.screen() instanceof CreateWorldScreen screen) {
                screen.getUiState().setName(gates != null ? "BuildPrint Gate Lab" : personalLibrary != null ? "BuildPrint Personal Library Lab" : redstone != null ? "BuildPrint Redstone Lab" : placementBatch != null ? "BuildPrint Placement Batch" : grounded ? "BuildPrint Woodland Placement" : capture ? "BuildPrint Voice Screenshots" : "BuildPrint Voice Creative Smoke");
                if (memoryLab != null || (grounded && (speechFixtures || catalogSmoke))) screen.getUiState().setSeed("6824916387318759037");
                screen.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                if ((capture && !grounded) || placementBatch != null || redstone != null || personalLibrary != null || gates != null) screen.getUiState().getNormalPresetList().stream()
                        .filter(entry -> entry.preset().is(net.minecraft.world.level.levelgen.presets.WorldPresets.FLAT))
                        .findFirst().ifPresent(screen.getUiState()::setWorldType);
                var create = CreateWorldScreen.class.getDeclaredMethod("onCreate");
                create.setAccessible(true);
                create.invoke(screen);
                stage++;
            } else if (stage >= 2 && client.level != null && client.player != null
                    && client.getSingleplayerServer() != null && client.player.isCreative()) {
                if (memoryLab != null) {
                    memoryLab.tick(client);
                } else if (gates != null) {
                    gates.tick(client);
                } else if (personalLibrary != null) {
                    personalLibrary.tick(client);
                } else if (redstone != null) {
                    redstone.tick(client);
                } else if (placementBatch != null) {
                    if (client.gui.screen() != null) client.gui.setScreen(null);
                    placementBatch.tick(client);
                } else {
                    runInWorld(client);
                }
            }
        } catch (Exception e) {
            LOG.error("CREATIVE SMOKE FAILED at stage " + stage, e);
            stage = -1;
            if (memoryLab != null) client.stop();
        }
    }

    private void runInWorld(Minecraft client) throws Exception {
        var player = client.player.blockPosition();
        switch (stage) {
            case 2 -> {
                if (!com.buildprint.api.BuildprintLibrary.isAvailable()) return;
                if (targetSmoke) {
                    if (worldReadyTick == 0) worldReadyTick = ticks + 40;
                    if (ticks < worldReadyTick) return;
                    if (client.gui.screen() != null) client.gui.setScreen(null);
                    origin = testWaterAim(client, player.offset(4, 0, 4), true).target();
                    var aim = new VoiceClient.Aim(client.level, player, origin);
                    bridge.execute(client, aim, "show boats");
                    captureTick = ticks + 10;
                    stage = 26;
                    return;
                }
                if (capture && client.gui.screen() != null) client.gui.setScreen(null);
                if (capture && worldReadyTick == 0) {
                    client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
                    worldReadyTick = ticks + 100;
                }
                if (capture && ticks < worldReadyTick) return;
                if (grounded) {
                    if (speechFixtures && !speechReady(client)) return;
                    BlockPos target = pickSite(client, player);
                    if (target == null) throw new IllegalStateException("No clear wooded site near spawn");
                    origin = target;
                    moved = origin;
                    stance = floor(client, target.getX(), target.getZ() - 4);
                    positionPlayer(client, stance, 0, 23);
                    captureTick = ticks + 38;
                    stage = 10;
                    return;
                }
                origin = capture ? player.offset(3, 0, 5) : player.offset(3, 4, 3);
                moved = origin.offset(2, 0, 0);
                var root = client.gameDirectory.toPath().resolve("schematics");
                try (var files = Files.walk(root)) {
                    var file = files.filter(p -> p.getFileName().toString().equals(capture ? "boats-brave-orca-x65-z44.schem" : "assetsjn-odd-iris-x538-z342.schem"))
                            .findFirst().orElseThrow();
                    bridge.execute(client, new VoiceClient.Aim(client.level, player, origin),
                            "show " + file.getFileName() + " here");
                }
                stage++;
            }
            case 26 -> {
                if (ticks < captureTick) return;
                if (!(client.gui.screen() instanceof BlueprintBook)) {
                    throw new IllegalStateException("Boat book was replaced by " + client.gui.screen());
                }
                if (client.gui.screen() instanceof BlueprintBook book && book.currentPage() == 0) {
                    book.turn(1);
                    captureTick = ticks + 4;
                    return;
                }
                screenshot(client, "boat-book-waterline-update");
                bridge.execute(client, new VoiceClient.Aim(client.level, player, origin), "show boat copper plane");
                stage = 3;
            }
            case 25 -> {
                int[] ids = BuildprintPlacements.ids();
                if (ids.length == 0) return;
                id = ids[ids.length - 1];
                checkOrigin(moved);
                bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), "remove");
                if (BuildprintPlacements.ids().length != 0) throw new IllegalStateException("Remove failed");
                LOG.info("TARGET SMOKE PASSED: waterline over submerged sand and open water, Copper Plane from the book, four relative height moves, boat ten, and remove");
                stage = -1;
                client.stop();
            }
            case 3 -> {
                int[] ids = BuildprintPlacements.ids();
                if (ids.length == 0) return;
                id = ids[ids.length - 1];
                checkOrigin(origin);
                if (targetSmoke) {
                    testWaterAim(client, player.offset(7, 0, 4), false);
                    var aim = testWaterAim(client, player.offset(9, 0, 4), true);
                    moved = aim.water();
                    bridge.execute(client, aim, "move it here");
                    checkOrigin(moved);
                    var noTarget = new VoiceClient.Aim(client.level, player, null);
                    bridge.execute(client, noTarget, "move it up three");
                    checkOrigin(moved.above(3));
                    bridge.execute(client, noTarget, "move it up one");
                    checkOrigin(moved.above(4));
                    bridge.execute(client, noTarget, "move it down one");
                    checkOrigin(moved.above(3));
                    bridge.execute(client, noTarget, "move it down three blocks");
                    checkOrigin(moved);
                    bridge.execute(client, aim, "remove");
                    bridge.execute(client, aim, "show boat ten");
                    stage = 25;
                    return;
                }
                if (catalogSmoke) {
                    moved = origin.offset(3, 0, -1);
                    bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), "move it here");
                    checkOrigin(moved);
                    bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), "turn it right ninety degrees");
                    checkOrigin(moved);
                    if (BuildprintPlacements.rotation(id) != 90) throw new IllegalStateException("Rotation mismatch");
                    LOG.info("CATALOG SMOKE PASSED: 64 boats, 72 barrels, scoped aliases, explicit sheet lookup, page navigation, selection, and center preserved through move and turn");
                    stage = -1;
                    return;
                }
                if (!grounded) {
                bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), "move it here");
                checkOrigin(moved);
                bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), "turn it right 90 degrees");
                if (BuildprintPlacements.rotation(id) != 90) throw new IllegalStateException("Rotation mismatch");
                }
                int[] bounds = BuildprintPlacements.bounds(id);
                scan: for (int y = bounds[1]; y <= bounds[4]; y++) {
                    for (int z = bounds[2]; z <= bounds[5]; z++) {
                        for (int x = bounds[0]; x <= bounds[3]; x++) {
                            String state = BuildprintPlacements.expectedIn(id, x, y, z);
                            var pos = new BlockPos(x, y, z);
                            if (state != null && !state.equals("minecraft:air") && client.level.getBlockState(pos).isAir()) {
                                changed = pos;
                                expected = state;
                                break scan;
                            }
                        }
                    }
                }
                if (changed == null) throw new IllegalStateException("No paste probe found");
                if (grounded) {
                    assertGrounded(client);
                    stance = floor(client, origin.getX() - 2, origin.getZ() - 5);
                    double dx = origin.getX() + 2.5 - (stance.getX() + 0.5);
                    double dz = origin.getZ() + 2.5 - (stance.getZ() + 0.5);
                    double dy = origin.getY() + 2.5 - (stance.getY() + 1.62);
                    positionPlayer(client, stance, (float) -Math.toDegrees(Math.atan2(dx, dz)),
                            (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
                    captureTick = ticks + 65;
                    stage = 5;
                    return;
                }
                if (capture) {
                    var server = client.getSingleplayerServer();
                    var playerId = client.player.getUUID();
                    double cx = (bounds[0] + bounds[3] + 1) / 2.0;
                    double cy = (bounds[1] + bounds[4] + 1) / 2.0;
                    double cz = (bounds[2] + bounds[5] + 1) / 2.0;
                    double distance = Math.max(7, Math.max(bounds[3] - bounds[0], bounds[5] - bounds[2]) * 0.85);
                    server.execute(() -> {
                        var p = server.getPlayerList().getPlayer(playerId);
                        if (p == null) return;
                        p.getAbilities().flying = true;
                        p.onUpdateAbilities();
                        p.teleportTo(p.level(), cx - distance * 0.7, cy + distance * 0.38,
                                cz - distance, java.util.Set.of(), -35f, 26f, true);
                    });
                    captureTick = ticks + 55;
                    stage = 5;
                    return;
                }
                paste(client, player);
            }
            case 10 -> {
                if (ticks < captureTick) return;
                assertGrounded(client);
                var aimed = bridge.aim(client);
                if (aimed == null || !origin.equals(aimed.target())) {
                    throw new IllegalStateException("Crosshair hit " + (aimed == null ? null : aimed.target())
                            + ", expected " + origin + ", player " + client.player.position());
                }
                LOG.info("GROUNDED AIM: crosshair target {} from {}", aimed.target(), player);
                if (catalogSmoke) {
                    var catalog = BlueprintCatalog.read(client.gameDirectory.toPath(),
                            net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir());
                    var transcripts = new java.util.HashMap<String, String>();
                    for (String row : Files.readAllLines(client.gameDirectory.toPath().resolve("catalog-voice-results.tsv"))) {
                        String[] fields = row.split("\t", 2);
                        transcripts.put(fields[0], fields[1]);
                    }
                    int checked = catalog.verifyVoiceCatalog(transcripts);
                    if (checked != 1531) throw new IllegalStateException("Expected 1,531 cataloged schematics, got " + checked);
                    LOG.info("ALL CATALOG LOOKUPS PASSED: {} scoped commands, Parakeet transcripts, and every category book", checked);
                    if (catalog.find("full sheets").entries().size() != 11) throw new IllegalStateException("Missing full sheets");
                    var alias = catalog.find("boat green pocket");
                    if (alias.browse() || alias.entries().size() != 1
                            || !alias.entries().getFirst().stem().startsWith("boats-peppy-juniper-")
                            || !catalog.find("full boat sheet").entries().getFirst().sheet()
                            || !catalog.find("boat brave orca").entries().getFirst().originalNickname().equals("brave orca")) {
                        throw new IllegalStateException("Alias or explicit full sheet lookup mismatch");
                    }
                    bridge.execute(client, aimed, "show me full sheets");
                    captureTick = ticks + 20;
                    stage = 13;
                } else {
                    bridge.execute(client, aimed, instruction("show", "show woodland cabin here"));
                    stage = 3;
                }
            }
            case 13 -> {
                if (ticks < captureTick) return;
                if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != 11) {
                    throw new IllegalStateException("Full sheet book did not open with 11 entries");
                }
                net.minecraft.client.Screenshot.grab(client.gameDirectory, "full-sheet-book.png",
                        client.gameRenderer.mainRenderTarget(), 1, message -> LOG.info("{}", message.getString()));
                var captured = new VoiceClient.Aim(client.level, player, origin);
                bridge.execute(client, captured, "close book");
                bridge.execute(client, captured, "show me cranes");
                captureTick = ticks + 20;
                stage = 14;
            }
            case 14 -> {
                if (ticks < captureTick) return;
                if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != 120) {
                    throw new IllegalStateException("Crane book did not open with 120 cranes");
                }
                net.minecraft.client.Screenshot.grab(client.gameDirectory, "crane-book.png",
                        client.gameRenderer.mainRenderTarget(), 1, message -> LOG.info("{}", message.getString()));
                var captured = new VoiceClient.Aim(client.level, player, origin);
                bridge.execute(client, captured, "close book");
                bridge.execute(client, captured, "show me barrels");
                captureTick = ticks + 20;
                stage = 12;
            }
            case 12 -> {
                if (ticks < captureTick) return;
                if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != 72) {
                    throw new IllegalStateException("Barrel book did not open with 72 barrels");
                }
                net.minecraft.client.Screenshot.grab(client.gameDirectory, "barrel-book.png",
                        client.gameRenderer.mainRenderTarget(), 1, message -> LOG.info("{}", message.getString()));
                var captured = new VoiceClient.Aim(client.level, player, origin);
                bridge.execute(client, captured, "close book");
                bridge.execute(client, captured, "show me boats");
                captureTick = ticks + 20;
                stage = 11;
            }
            case 11 -> {
                if (ticks < captureTick) return;
                if (!(client.gui.screen() instanceof BlueprintBook book) || book.totalEntries() != 64) {
                    throw new IllegalStateException("Boat book did not open with 64 boats");
                }
                net.minecraft.client.Screenshot.grab(client.gameDirectory, "boat-book.png",
                        client.gameRenderer.mainRenderTarget(), 1, message -> LOG.info("{}", message.getString()));
                bridge.execute(client, new VoiceClient.Aim(client.level, player, origin), "next page");
                if (book.currentPage() != 1) throw new IllegalStateException("Book did not advance to page 2");
                bridge.execute(client, new VoiceClient.Aim(client.level, player, origin), "previous page");
                if (book.currentPage() != 0) throw new IllegalStateException("Book did not return to page 1");
                bridge.execute(client, new VoiceClient.Aim(client.level, player, origin), "choose option one");
                stage = 3;
            }
            case 5 -> {
                if (ticks < captureTick) return;
                if (client.gui.screen() != null) {
                    client.gui.setScreen(null);
                    captureTick = ticks + 20;
                    return;
                }
                var preview = SchematicManager.get(id);
                if (!preview.isShownByUser()) {
                    preview.setVisible(true);
                    captureTick = ticks + 25;
                    return;
                }
                screenshot(client, "01-blueprint-placed-clean");
                captureTick = ticks + 15;
                stage = 6;
            }
            case 6 -> {
                if (ticks < captureTick) return;
                paste(client, player);
            }
            case 7 -> {
                if (ticks < captureTick) return;
                screenshot(client, "02-build-created-clean");
                captureTick = ticks + 15;
                stage = 8;
            }
            case 8 -> {
                if (ticks < captureTick) return;
                remove(client, player);
                captureTick = ticks + 25;
                stage = 9;
            }
            case 9 -> {
                if (ticks < captureTick) return;
                screenshot(client, "03-blueprint-removed-clean");
                stage = -1;
            }
            case 4 -> {
                if (PasteService.busy() || client.level.getBlockState(changed).isAir()) return;
                if (capture) {
                    captureTick = ticks + 230;
                    stage = 7;
                } else {
                    remove(client, player);
                    stage = -1;
                }
            }
        }
    }

    private boolean speechReady(Minecraft client) {
        if (transcripts == null) {
            var root = client.gameDirectory.toPath().resolve("speech-fixtures");
            transcripts = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                var results = new java.util.HashMap<String, String>();
                for (String action : java.util.List.of("show", "paste", "remove")) {
                    try (var audio = javax.sound.sampled.AudioSystem.getAudioInputStream(root.resolve(action + ".wav").toFile())) {
                        String transcript = VoiceClient.transcribe(audio.readAllBytes());
                        LOG.info("LOCAL VOICE FIXTURE {}: {}", action, transcript);
                        results.put(action, transcript);
                    } catch (java.io.IOException | javax.sound.sampled.UnsupportedAudioFileException e) {
                        throw new IllegalStateException("Could not play speech fixture " + action, e);
                    }
                }
                return results;
            });
        }
        if (!transcripts.isDone()) return false;
        transcripts.join();
        return true;
    }

    private String instruction(String action, String typed) {
        return speechFixtures ? transcripts.join().get(action) : typed;
    }

    private static BlockPos floor(Minecraft client, int x, int z) {
        int y = client.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new BlockPos(x, y, z);
    }

    private static boolean clearFloor(Minecraft client, BlockPos p) {
        var support = client.level.getBlockState(p.below());
        return (support.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                || support.is(net.minecraft.world.level.block.Blocks.DIRT)
                || support.is(net.minecraft.world.level.block.Blocks.STONE))
                && client.level.getBlockState(p).isAir() && client.level.getBlockState(p.above()).isAir();
    }

    private static BlockPos pickSite(Minecraft client, BlockPos spawn) {
        BlockPos best = null;
        int bestScore = Integer.MIN_VALUE;
        for (int x = spawn.getX() - 95; x <= spawn.getX() + 95; x++) {
            for (int z = spawn.getZ() - 95; z <= spawn.getZ() + 95; z++) {
                BlockPos target = floor(client, x, z);
                if (!clearFloor(client, target)) continue;
                if (!clearFloor(client, floor(client, x - 2, z - 5))
                        || !clearFloor(client, floor(client, x, z - 4))
                        || floor(client, x, z - 4).getY() != target.getY()) continue;
                boolean clear = true;
                for (int dx = 0; dx < 5 && clear; dx++) {
                    for (int dz = 0; dz < 5 && clear; dz++) {
                        BlockPos top = floor(client, x + dx, z + dz);
                        if (top.getY() > target.getY() || top.getY() < target.getY() - 2) clear = false;
                        for (int dy = 0; dy < 6 && clear; dy++) {
                            var candidate = client.level.getBlockState(target.offset(dx, dy, dz));
                            if (!candidate.canBeReplaced() || !candidate.getFluidState().isEmpty()) clear = false;
                        }
                    }
                }
                if (!clear) continue;
                for (int dz = -3; dz < 0; dz++) {
                    var along = floor(client, x, z + dz);
                    if (along.getY() > target.getY()
                            || !client.level.getBlockState(target.offset(0, 0, dz)).isAir()) clear = false;
                }
                if (!clear) continue;
                int trees = 0;
                int relief = 0;
                for (int dx = -8; dx <= 12; dx += 2) {
                    for (int dz = 6; dz <= 26; dz += 2) {
                        var top = floor(client, x + dx, z + dz);
                        if (client.level.getBlockState(top.below()).is(net.minecraft.tags.BlockTags.LOGS)
                                || client.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                                x + dx, z + dz) > top.getY()) trees++;
                        relief = Math.max(relief, Math.abs(top.getY() - target.getY()));
                    }
                }
                int score = Math.min(trees, 40) * 3 + Math.min(relief, 20) * 5;
                if (trees >= 3 && score > bestScore) {
                    best = target;
                    bestScore = score;
                }
            }
        }
        if (best != null) LOG.info("Selected wooded site {} with terrain score {}", best, bestScore);
        return best;
    }

    private static void positionPlayer(Minecraft client, BlockPos at, float yaw, float pitch) {
        var server = client.getSingleplayerServer();
        var uuid = client.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(uuid);
            if (player == null) return;
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            player.teleportTo(player.level(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                    java.util.Set.of(), yaw, pitch, true);
        });
    }

    private static void assertGrounded(Minecraft client) {
        if (client.player.getAbilities().flying || !client.player.onGround()) {
            throw new IllegalStateException("Player is not standing on the ground: " + client.player.position());
        }
    }

    private void paste(Minecraft client, BlockPos player) {
                bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), instruction("paste", "make it real"));
                if (!(client.gui.screen() instanceof PasteScreen)) throw new IllegalStateException("No paste confirmation");
                client.gui.setScreen(null);
                PasteService.paste(SchematicManager.get(id));
                stage = 4;
    }

    private void remove(Minecraft client, BlockPos player) {
                var actual = client.level.getBlockState(changed);
                if (actual.isAir()) return;
                if (!actual.toString().equals("Block{" + expected.replaceFirst("\\[", "}["))
                        && !actual.toString().equals("Block{" + expected + "}")) {
                    throw new IllegalStateException("Paste mismatch " + expected + " / " + actual);
                }
                bridge.execute(client, new VoiceClient.Aim(client.level, player, moved), instruction("remove", "remove the blueprint"));
                if (BuildprintPlacements.exists(id) || !client.level.getBlockState(changed).equals(actual)) {
                    throw new IllegalStateException("Removal did not preserve pasted block");
                }
                LOG.info("CREATIVE SMOKE PASSED: {}. Verified {} at {}",
                        grounded ? "grounded crosshair placement, paste and unload" : "load, move, rotate, paste and unload",
                        actual, changed);
    }

    private VoiceClient.Aim testWaterAim(Minecraft client, BlockPos base, boolean sand) {
        var player = client.player;
        var position = player.position();
        float pitch = player.getXRot();
        var originalHit = client.hitResult;
        var blocks = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        BlockPos water = base.below(sand ? 1 : 2);
        try {
            for (int depth = 0; depth < 34; depth++) client.level.setBlock(base.below(depth), blocks, 2);
            client.level.setBlock(water, net.minecraft.world.level.block.Blocks.WATER.defaultBlockState(), 2);
            if (sand) client.level.setBlock(water.below(), net.minecraft.world.level.block.Blocks.SAND.defaultBlockState(), 2);
            player.setPos(base.getX() + 0.5, base.getY() + 5, base.getZ() + 0.5);
            player.setXRot(90);
            client.hitResult = sand ? new net.minecraft.world.phys.BlockHitResult(
                    net.minecraft.world.phys.Vec3.atCenterOf(water.below()), net.minecraft.core.Direction.UP,
                    water.below(), false) : null;
            BlockPos expected = water.above();
            var actual = bridge.aim(client);
            if (!expected.equals(actual.target()) || !water.above().equals(actual.water())) {
                throw new IllegalStateException("Unexpected solid and water targets: " + actual);
            }
            if (sand) {
                player.setPos(base.getX() + 0.5, water.getY() + 0.5 - player.getEyeHeight(), base.getZ() + 0.5);
                if (!water.equals(bridge.aim(client).target())) {
                    throw new IllegalStateException("Underwater aim did not retain the sand target");
                }
                player.setPos(base.getX() + 0.5, base.getY() + 5, base.getZ() + 0.5);
                BlockPos shore = water.above();
                client.level.setBlock(shore, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 2);
                client.hitResult = null;
                var blocked = bridge.aim(client);
                if (!shore.above().equals(blocked.target()) || blocked.water() != null) {
                    throw new IllegalStateException("Water aim went through a solid block");
                }
                client.level.setBlock(shore, blocks, 2);
            }
            return actual;
        } finally {
            player.setPos(position.x, position.y, position.z);
            player.setXRot(pitch);
            client.hitResult = originalHit;
        }
    }

    private void checkOrigin(BlockPos pos) {
        var build = SchematicManager.get(id);
        if (!VoiceClient.worldAnchor(build, VoiceClient.occupiedAnchor(build)).equals(pos)) {
            throw new IllegalStateException("Placement origin mismatch");
        }
    }
}
