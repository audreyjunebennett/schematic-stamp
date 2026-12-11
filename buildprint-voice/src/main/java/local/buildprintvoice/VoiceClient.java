package local.buildprintvoice;

import com.buildprint.api.BuildprintLibrary;
import com.buildprint.client.gui.PasteScreen;
import com.buildprint.schematic.SchematicManager;
import com.buildprint.client.BuildprintQuickActions;
import com.buildprint.client.paste.PasteService;
import com.buildprint.schematic.LoadedSchematic;
import com.buildprint.schematic.compare.PlacementTransform;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import com.mojang.blaze3d.platform.InputConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.*;
import java.nio.file.Files;
import java.nio.file.Path;

public final class VoiceClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("BuildPrint Voice");
    private static final AudioFormat FORMAT = new AudioFormat(16000, 16, 1, true, false);
    private KeyMapping key;
    private boolean held;
    private boolean busy;
    private Aim bookAim;
    private BlockPos activeAnchor = BlockPos.ZERO;
    private Recording recording;
    private boolean warmed;
    private ClientLevel activeLevel;
    private int activeId = -1;
    private RedstoneComponent activeComponent;
    private BlueprintCatalog.Entry activeEntry;
    private Snapshot snapshot;
    private record Snapshot(ClientLevel level, int placement, String filename, int waitTicks) {}
    private boolean portMarkers;
    private int portTick;
    private record Tracked(BlockPos anchor, RedstoneComponent component, BlueprintCatalog.Entry entry) {}
    private final java.util.Map<Integer, Tracked> tracked = new java.util.HashMap<>();
    /** Ghost builds made by wire commands; they never become the build other commands act on. */
    private static final java.util.Set<Integer> WIRES = new java.util.HashSet<>();
    private record PendingWire(int build, RedstoneComponent.Port port) {}
    private PendingWire pendingWire;

    record Aim(ClientLevel level, BlockPos player, BlockPos target, BlockPos water) {
        Aim(ClientLevel level, BlockPos player, BlockPos target) {
            this(level, player, target, null);
        }
    }

    @Override
    public void onInitializeClient() {
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.buildprintvoice.record", InputConstants.KEY_F8, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        if (Boolean.getBoolean("buildprintvoice.smoke")) {
            ClientTickEvents.END_CLIENT_TICK.register(new CreativeSmoke(this)::tick);
        }
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
                dispatcher.register(ClientCommands.literal("buildvoice")
                        .then(ClientCommands.argument("instruction", StringArgumentType.greedyString())
                                .executes(context -> {
                                    Minecraft client = Minecraft.getInstance();
                                    execute(client, aim(client), StringArgumentType.getString(context, "instruction"));
                                    return 1;
                                }))));
    }

    Aim aim(Minecraft client) {
        if (client.player == null || client.level == null) return null;
        var eye = client.player.getEyePosition();
        var end = eye.add(client.player.getViewVector(1).scale(32));
        var surface = client.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.WATER, client.player));
        BlockPos water = surface.getType() == HitResult.Type.BLOCK
                && client.level.getFluidState(surface.getBlockPos()).is(FluidTags.WATER)
                && surface.getDirection() == net.minecraft.core.Direction.UP ? surface.getBlockPos().above() : null;
        BlockPos eyeBlock = BlockPos.containing(eye);
        var eyeFluid = client.level.getFluidState(eyeBlock);
        boolean underwater = eyeFluid.is(FluidTags.WATER)
                && eye.y < eyeBlock.getY() + eyeFluid.getHeight(client.level, eyeBlock);
        BlockPos target;
        if (water != null && !underwater) {
            target = water;
        } else if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            target = hit.getBlockPos().relative(hit.getDirection());
        } else {
            var solid = client.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE, client.player));
            target = solid.getType() == HitResult.Type.BLOCK
                    ? solid.getBlockPos().relative(solid.getDirection()) : water;
        }
        return new Aim(client.level, client.player.blockPosition(), target, water);
    }

    private void tick(Minecraft client) {
        capturePendingSnapshot(client);
        if (portMarkers && client.level != null && client.level == activeLevel && ++portTick % 8 == 0) {
            var build = SchematicManager.get(activeId);
            if (build != null && build.isVisible() && activeComponent != null) drawPorts(client, build);
        }
        Screen screen = client.gui.screen();
        boolean down = client.level != null && client.player != null && (screen == null
                ? key.isDown() || bookKeyDown() : screen instanceof BlueprintBook && bookKeyDown());
        if (client.level != null && !warmed && !Boolean.getBoolean("buildprintvoice.smoke")) {
            warmed = true;
            SpeechWorker.warm();
        }
        if (recording != null && (recording.aim.level() != client.level
                || (screen != null && !(screen instanceof BlueprintBook)))) {
            recording.stop();
            recording = null;
        }
        if (down && !held) {
            try {
                recording = new Recording(client, screen instanceof BlueprintBook ? bookAim : aim(client));
                message(client, "Listening…");
            } catch (LineUnavailableException | IllegalArgumentException e) {
                recording = null;
                message(client, "Microphone unavailable");
                LOG.warn("Microphone unavailable", e);
            }
        }
        if (recording != null && held) {
            recording.updateAim(screen instanceof BlueprintBook ? bookAim : aim(client));
        }
        if (!down && recording != null) recording.stop();
        held = down;
    }

    private boolean bookKeyDown() {
        var bound = KeyMappingHelper.getBoundKeyOf(key);
        return bound.getType() == InputConstants.Type.KEYBOARD && bound.getValue() > 0
                && InputConstants.isKeyDown(bound.getValue());
    }

    private static void message(Minecraft client, String text) {
        if (client.player != null) client.player.sendOverlayMessage(Component.literal(text));
        LOG.info("{}", text);
    }

    void execute(Minecraft client, Aim aim, String instruction) {
        if (aim == null || client.level != aim.level()) return;
        var intent = VoiceCommand.parse(instruction);
        if (intent.onWater()) {
            if (aim.water() == null) {
                message(client, "Aim at the top of the water");
                return;
            }
            aim = new Aim(aim.level(), aim.player(), aim.water(), aim.water());
            if (client.gui.screen() instanceof BlueprintBook) client.gui.setScreen(null);
        }
        if (client.gui.screen() instanceof BlueprintBook book) {
            switch (intent.action()) {
                case NEXT -> book.turn(1);
                case PREVIOUS -> book.turn(-1);
                case BOAT_SLOT -> {
                    if (!book.getTitle().getString().equals("Boats")) {
                        find(client, bookAim, intent.name(), intent.amount());
                    } else if (!book.chooseSlot(intent.amount())) {
                        message(client, "That boat option is not on this page");
                    }
                }
                case CHOOSE -> {
                    if (!book.chooseSlot(intent.amount())) message(client, "Choose an option on this page");
                }
                case CLOSE -> client.gui.setScreen(null);
                case MOVE -> {
                    client.gui.setScreen(null);
                    execute(client, bookAim, instruction);
                }
                case SHOW, CHOOSE_NAME -> {
                    if (!book.chooseNamed(intent.name())) {
                        if (intent.action() == VoiceCommand.Action.SHOW && intent.name().matches("boats? .+")) {
                            find(client, bookAim, intent.name());
                        } else {
                            message(client, "Choose a blueprint by name or option number");
                        }
                    }
                }
                case HELP -> showHelp(client);
                default -> message(client, "Say next page, previous page, choose option one, choose <name>, close book, or help");
            }
            return;
        }
        switch (intent.action()) {
            case HELP -> {
                showHelp(client);
                return;
            }
            case UNKNOWN -> {
                message(client, "Instruction not recognized. Say \"help\" for commands.");
                return;
            }
            case UNSUPPORTED_AXIS -> {
                message(client, "BuildPrint supports rotation around Y");
                return;
            }
            case SCREENSHOT -> {
                queueSnapshot(client);
                return;
            }
            case FAVORITES, HISTORY, RECALL -> {
                openPersonal(client, aim, intent.action());
                return;
            }
            case SHOW, BOAT_SLOT -> {
                find(client, aim, intent.name(), intent.amount());
                return;
            }
            case CLOSE -> {
                if (AxiomBridge.installed()) {
                    axiom(client, "ESCAPE", "Cancelled");
                } else {
                    message(client, "Open the blueprint book first");
                }
                return;
            }
            case NEXT, PREVIOUS, CHOOSE, CHOOSE_NAME -> {
                message(client, "Open the blueprint book first");
                return;
            }
            case UNDO -> {
                // Axiom's editor open → its history. Otherwise BuildPrint's paste undo first, then Axiom.
                boolean pasteFirst = intent.amount() == 1 || !AxiomBridge.editorOpen();
                var refusal = PasteService.undoRefusal(client);
                if (pasteFirst && refusal == null && PasteService.undo()) {
                    message(client, "Undoing " + PasteService.undoName());
                } else if (intent.amount() != 1 && AxiomBridge.installed()
                        && AxiomBridge.action("UNDO") == AxiomBridge.Result.DONE) {
                    message(client, "Axiom: undone");
                } else {
                    message(client, refusal != null ? refusal.getString() : "Nothing to undo");
                }
                return;
            }
            case REDO -> {
                if (!AxiomBridge.installed()) {
                    message(client, "BuildPrint has no redo. Say \"make it real\" to paste it again.");
                } else {
                    axiom(client, "REDO", "Axiom: redone");
                }
                return;
            }
            case AXIOM -> {
                boolean forBuildprint = intent.amount() == 1 && (!AxiomBridge.installed() || !AxiomBridge.editorOpen());
                if (!forBuildprint) {
                    axiom(client, intent.name(), switch (intent.name()) {
                        case "COPY" -> "Axiom: copied";
                        case "CUT" -> "Axiom: cut";
                        case "PASTE" -> "Axiom: pasting";
                        case "DELETE" -> "Axiom: deleted";
                        case "DUPLICATE" -> "Axiom: duplicated";
                        case "ENTER" -> "Axiom: confirmed";
                        case "ESCAPE" -> "Axiom: selection cleared";
                        case "ROTATE_PLACEMENT" -> "Axiom: rotated";
                        case "FLIP_PLACEMENT" -> "Axiom: flipped";
                        default -> "Axiom: done";
                    });
                    return;
                }
                intent = new VoiceCommand.Intent(VoiceCommand.Action.PASTE);
            }
            case AXIOM_EDITOR -> {
                if (!AxiomBridge.installed()) {
                    message(client, "Axiom is not installed");
                    return;
                }
                var result = AxiomBridge.editor(intent.amount());
                message(client, switch (result) {
                    case DONE -> AxiomBridge.editorOpen() ? "Axiom editor open" : "Axiom editor closed";
                    case NOTHING -> intent.amount() == 1 ? "Axiom editor is already open" : "Axiom editor is already closed";
                    case MISSING -> "This Axiom version doesn't let voice open its editor";
                });
                return;
            }
            case ROTATE, FLIP -> {
                if (AxiomBridge.editorOpen()) {
                    axiom(client, intent.action() == VoiceCommand.Action.FLIP ? "FLIP_PLACEMENT" : "ROTATE_PLACEMENT",
                            intent.action() == VoiceCommand.Action.FLIP ? "Axiom: flipped" : "Axiom: rotated");
                    return;
                }
            }
            case CANCEL_PASTE -> {
                if (!PasteService.busy()) {
                    message(client, "No paste is running");
                } else {
                    PasteService.cancel();
                    message(client, "Paste stopped");
                }
                return;
            }
            case QUICK -> {
                runQuick(client, intent.name(), intent.amount());
                return;
            }
            case WIRE, WIRE_START, WIRE_END, WIRE_CLEAR, PORT_INFO -> {
                wireCommand(client, aim, intent);
                return;
            }
            default -> {}
        }

        retarget(client, aim, intent.action() != VoiceCommand.Action.MOVE || intent.amount() != 0);
        var build = activeLevel == aim.level() ? SchematicManager.get(activeId) : null;
        if (build == null || !build.isPresent()) {
            message(client, "Show a blueprint first");
            return;
        }
        if (intent.action() == VoiceCommand.Action.EXPORT) {
            exportSnapshot(client, build, intent.name());
        } else if (switch (intent.action()) {
            case NAME, CLEAR_NAME, FAVORITE, UNFAVORITE -> true;
            default -> false;
        }) {
            editPersonal(client, intent);
        } else if (intent.action() == VoiceCommand.Action.SHOW_PORTS || intent.action() == VoiceCommand.Action.HIDE_PORTS) {
            if (activeComponent == null || activeComponent.safePorts().isEmpty()) {
                message(client, "No mapped ports for this blueprint");
                return;
            }
            portMarkers = intent.action() == VoiceCommand.Action.SHOW_PORTS;
            if (portMarkers) message(client, "Green inputs · orange outputs");
        } else if (intent.action() == VoiceCommand.Action.MOVE) {
            int vertical = intent.amount();
            BlockPos pos = vertical == 0 ? aim.target() : worldAnchor(build, activeAnchor).above(vertical);
            if (pos == null) {
                message(client, "Aim at a block or water to move the blueprint");
                return;
            }
            if (vertical != 0 && client.level.isOutsideBuildHeight(pos)) {
                message(client, "That move would put the blueprint anchor outside the world build height");
                return;
            }
            setAnchor(build, activeAnchor, pos);
            message(client, "Moved " + build.displayName() + " to " + pos.toShortString());
        } else if (intent.action() == VoiceCommand.Action.ROTATE) {
            int degrees = intent.amount();
            BlockPos centre = worldAnchor(build, activeAnchor);
            build.placement().setRotation(build.placement().rotation.turned(degrees / 90));
            setAnchor(build, activeAnchor, centre);
            message(client, "Rotated " + build.displayName() + " " + degrees + " degrees clockwise");
        } else if (intent.action() == VoiceCommand.Action.REMOVE) {
            SchematicManager.remove(activeId);
            tracked.remove(activeId);
            activeId = -1;
            portMarkers = false;
            activeComponent = null;
            activeEntry = null;
            message(client, "Blueprint removed");
        } else if (intent.action() == VoiceCommand.Action.FLIP) {
            BlockPos centre = worldAnchor(build, activeAnchor);
            build.placement().toggleFlip();
            setAnchor(build, activeAnchor, centre);
            message(client, (build.placement().flipped ? "Flipped " : "Unflipped ") + build.displayName());
        } else if (intent.action() == VoiceCommand.Action.LOCK || intent.action() == VoiceCommand.Action.UNLOCK) {
            boolean lock = intent.action() == VoiceCommand.Action.LOCK;
            build.placement().setLocked(lock);
            message(client, (lock ? "Locked " : "Unlocked ") + build.displayName());
        } else if (intent.action() == VoiceCommand.Action.PASTE) {
            if (!client.player.isCreative()) {
                message(client, "Switch to creative to paste the blueprint");
                return;
            }
            client.gui.setScreen(new PasteScreen(client.gui.screen(), build));
            message(client, "Review and confirm the paste");
        }
    }

    private void find(Minecraft client, Aim aim, String name) {
        find(client, aim, name, 0);
    }

    private void find(Minecraft client, Aim aim, String name, int slot) {
        if (busy) {
            message(client, "A blueprint request is already running");
            return;
        }
        try {
            var catalog = BlueprintCatalog.read(client.gameDirectory.toPath(), FabricLoader.getInstance().getConfigDir());
            var personal = personal();
            var named = catalog.byFile(personal.fileForNickname(BlueprintCatalog.normalize(name)));
            if (named != null) {
                if (aim.target() == null) message(client, "Aim at a block to place the blueprint");
                else {
                    if (client.gui.screen() instanceof BlueprintBook) client.gui.setScreen(null);
                    load(client, aim, personal.decorate(named));
                }
                return;
            }
            var result = catalog.find(name);
            if (result.entries().isEmpty()) {
                message(client, "No blueprint named " + name);
                return;
            }
            if (slot > 0) {
                if (aim.target() == null) message(client, "Aim at a block or water to place the blueprint");
                else if (slot > result.entries().size()) message(client, "No boat at number " + slot);
                else {
                    if (client.gui.screen() instanceof BlueprintBook) client.gui.setScreen(null);
                    load(client, aim, personal.decorate(result.entries().get(slot - 1)));
                }
            } else if (result.browse()) {
                openBook(client, aim, result.label(), result.entries().stream().map(personal::decorate).toList());
            } else if (aim.target() == null) {
                message(client, "Aim at a block to place the blueprint");
            } else {
                if (client.gui.screen() instanceof BlueprintBook) client.gui.setScreen(null);
                load(client, aim, personal.decorate(result.entries().getFirst()));
            }
        } catch (java.io.IOException e) {
            LOG.warn("Could not read the schematic library", e);
            message(client, "Could not read the schematic library");
        }
    }

    private void queueSnapshot(Minecraft client) {
        var build = activeLevel == client.level ? SchematicManager.get(activeId) : null;
        String stem = build == null ? "blueprint-view" : BlueprintCatalog.normalize(build.displayName()).replace(' ', '-');
        String timestamp = java.time.LocalDateTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        client.player.sendOverlayMessage(Component.empty());
        snapshot = new Snapshot(client.level, build == null ? -1 : activeId, stem + "-" + timestamp + ".png", 3);
    }

    private void capturePendingSnapshot(Minecraft client) {
        var pending = snapshot;
        if (pending == null) return;
        if (client.level != pending.level() || pending.placement() >= 0
                && (activeId != pending.placement() || SchematicManager.get(activeId) == null)) {
            snapshot = null;
            return;
        }
        if (pending.waitTicks() > 0) {
            snapshot = new Snapshot(pending.level(), pending.placement(), pending.filename(), pending.waitTicks() - 1);
            return;
        }
        snapshot = null;
        net.minecraft.client.Screenshot.grab(client.gameDirectory, pending.filename(),
                client.gameRenderer.mainRenderTarget(), 1,
                result -> client.execute(() -> message(client, result.getString())));
    }

    private void exportSnapshot(Minecraft client, LoadedSchematic build, String requestedName) {
        String base = requestedName.isBlank() ? build.displayName() + " snapshot" : requestedName;
        String name = BlueprintCatalog.normalize(base);
        if (name.isBlank() || name.length() > 64) {
            message(client, "Choose a snapshot name of up to 64 letters and numbers");
            return;
        }
        if (!BuildprintLibrary.save("buildprintvoice", build.id(), name,
                path -> message(client, path == null ? "Could not save the schematic snapshot" : "Saved schematic snapshot: " + path))) {
            message(client, "Could not start the schematic snapshot");
        }
    }

    private static PersonalLibrary personal() throws java.io.IOException {
        return PersonalLibrary.read(FabricLoader.getInstance().getConfigDir());
    }

    private static final String[] HELP_LINES = {
            "BuildPrint Voice — hold F8, aim at a block, speak; pause to chain commands.",
            "Browse: \"show me boats\" (any category: barrels, cranes, miscellaneous, full sheets, redstone components/gates/latches/adders), \"show my favorites\", \"show placement history\".",
            "In a book (8 per page): \"next page\", \"previous page\", \"choose option three\", \"choose brave orca\", \"close book\".",
            "Place: \"preview the boat brave orca here\", \"show boat ten\", \"show <file name> here\", \"show the last blueprint here\". Add \"on water\" to sit at the waterline.",
            "Adjust: \"move it here\", \"move it up three blocks\", \"turn it left 90 degrees\" (90/180/270, left/right), \"remove the blueprint\", \"make it real\" (creative paste), \"flip it\", \"lock it\". Aim at a build to pick it.",
            "BuildPrint: \"undo\", \"stop pasting\", \"easy place on/off\", \"easy break on/off\", \"printer on/off\", \"layers on/off\", \"layer up/down\", \"hide all\", \"show all\", \"hide this build\", \"change the filter\", \"open the menu\", \"open settings\", \"take from the chests\".",
            "Axiom: \"undo\", \"redo\", \"copy\", \"cut\", \"paste\", \"delete that\", \"duplicate\", \"rotate the selection\", \"flip the selection\", \"confirm\", \"cancel\", \"open/close the editor\".",
            "Redstone: \"show ports\" / \"hide ports\", \"what are the ports\" (names and expected signals), \"how do I set it up\" (what to load first).",
            "Wires: \"run the switch to here\", \"run output to here\", \"connect A to this switch\", or aim at a port and say \"connect this port\", then aim and say \"to here\" (another circuit's port works too). \"remove the wires\".",
            "Personal: \"call this <name>\", \"clear nickname\", \"favorite this\", \"unfavorite this\".",
            "Save: \"take a snapshot\" (PNG), \"save schematic snapshot as <name>\" (.litematic). Fillers like \"please\" or \"can you\" are ignored."
    };

    private void showHelp(Minecraft client) {
        if (client.player != null) for (String line : HELP_LINES) client.player.sendSystemMessage(Component.literal(line));
        message(client, "Voice commands listed in chat");
    }

    private void openBook(Minecraft client, Aim aim, String title, java.util.List<BlueprintCatalog.Entry> entries) {
        openBook(client, aim, title, entries, index -> "");
    }

    private void openBook(Minecraft client, Aim aim, String title, java.util.List<BlueprintCatalog.Entry> entries,
                          java.util.function.IntFunction<String> detail) {
        bookAim = aim;
        client.gui.setScreen(new BlueprintBook(title, entries, aim.target() != null, entry -> {
            if (client.level != aim.level() || busy) return;
            client.gui.setScreen(null);
            load(client, aim, entry);
        }, detail));
    }

    private void openPersonal(Minecraft client, Aim aim, VoiceCommand.Action action) {
        if (busy) return;
        try {
            var library = personal();
            var catalog = BlueprintCatalog.read(client.gameDirectory.toPath(), FabricLoader.getInstance().getConfigDir());
            var history = library.history().stream().filter(event -> catalog.byFile(event.file()) != null).toList();
            var files = action == VoiceCommand.Action.FAVORITES ? library.favorites()
                    : history.stream().map(PersonalLibrary.Placement::file).toList();
            var entries = files.stream().map(catalog::byFile).filter(java.util.Objects::nonNull).map(library::decorate).toList();
            if (entries.isEmpty()) {
                message(client, action == VoiceCommand.Action.FAVORITES ? "No favorites yet" : "No available placements in history");
            } else if (action == VoiceCommand.Action.RECALL) {
                if (aim.target() == null) message(client, "Aim at a block to recall the last blueprint");
                else load(client, aim, entries.getFirst());
            } else if (action == VoiceCommand.Action.FAVORITES) {
                openBook(client, aim, "Favorites", entries);
            } else {
                openBook(client, aim, "Placement History", entries, index -> describePlacement(history.get(index)));
            }
        } catch (java.io.IOException e) {
            LOG.warn("Could not read personal blueprints", e);
            message(client, "Could not read personal blueprints");
        }
    }

    private static String describePlacement(PersonalLibrary.Placement event) {
        String when = java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm")
                .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.parse(event.placedAt()));
        return when + " · " + event.dimension() + " · " + event.x() + ", " + event.y() + ", " + event.z();
    }

    private void editPersonal(Minecraft client, VoiceCommand.Intent intent) {
        if (activeEntry == null) return;
        try {
            var library = personal();
            if (intent.action() == VoiceCommand.Action.NAME) {
                String name = BlueprintCatalog.normalize(intent.name());
                var catalog = BlueprintCatalog.read(client.gameDirectory.toPath(), FabricLoader.getInstance().getConfigDir());
                String other = library.fileForNickname(name);
                var collision = catalog.find(name);
                if (!name.matches("[a-z]+(?: [a-z]+){0,3}") || name.length() > 40
                        || VoiceCommand.parse(name).action() != VoiceCommand.Action.UNKNOWN
                        || VoiceCommand.parse("preview " + name + " here").action() != VoiceCommand.Action.SHOW
                        || other != null && !other.equals(activeEntry.file())
                        || collision.browse() || collision.entries().stream().anyMatch(e -> !e.file().equals(activeEntry.file()))) {
                    message(client, "Choose one to four words that are free in the catalog");
                    return;
                }
                library.name(activeEntry.file(), name);
                message(client, "Nickname saved: " + BlueprintCatalog.title(name));
            } else if (intent.action() == VoiceCommand.Action.CLEAR_NAME) {
                library.name(activeEntry.file(), "");
                message(client, "Nickname cleared");
            } else {
                boolean add = intent.action() == VoiceCommand.Action.FAVORITE;
                library.favorite(activeEntry.file(), add);
                message(client, add ? "Added to favorites" : "Removed from favorites");
            }
        } catch (java.io.IOException e) {
            LOG.warn("Could not save personal blueprints", e);
            message(client, "Could not save personal blueprints");
        }
    }

    private void load(Minecraft client, Aim aim, BlueprintCatalog.Entry entry) {
        String file = entry.file();
        BlockPos pos = aim.target();
        busy = true;
        if (!BuildprintLibrary.load("buildprintvoice", file, new int[]{pos.getX(), pos.getY(), pos.getZ()}, id ->
                client.execute(() -> {
                    busy = false;
                    if (client.level != aim.level()) return;
                    if (id < 0) {
                        message(client, "BuildPrint could not load " + file);
                        return;
                    }
                    var build = SchematicManager.get(id);
                    if (build == null) return;
                    activeId = id;
                    activeLevel = aim.level();
                    activeComponent = entry.component();
                    activeEntry = entry;
                    portMarkers = false;
                    activeAnchor = occupiedAnchor(build);
                    if (entry.anchor() != null && !entry.anchor().equals(activeAnchor)) {
                        LOG.info("Recalculated anchor for {}: {} -> {}", entry.file(), entry.anchor(), activeAnchor);
                    }
                    setAnchor(build, activeAnchor, pos);
                    tracked.put(id, new Tracked(activeAnchor, activeComponent, activeEntry));
                    try {
                        personal().placed(entry.file(), aim.level().dimension().identifier().toString(), pos);
                    } catch (java.io.IOException e) {
                        LOG.warn("Could not save blueprint placement history", e);
                        message(client, "Blueprint placed. Could not save placement history.");
                        return;
                    }
                    message(client, "Showing " + BlueprintCatalog.title(entry.nickname()) + " at " + pos.toShortString());
                }))) {
            busy = false;
            message(client, "BuildPrint rejected the load request");
        }
    }

    static final String WIRE_FOLDER = "buildprintvoice-wires";
    private static final java.util.Set<String> SWITCHES = java.util.Set.of("minecraft:lever", "minecraft:redstone_block",
            "minecraft:daylight_detector", "minecraft:observer", "minecraft:target", "minecraft:redstone_torch",
            "minecraft:redstone_wall_torch");
    private static final java.util.List<String> PART_WORDS = java.util.List.of("redstone", "repeater", "comparator",
            "lever", "button", "pressure_plate", "piston", "observer", "lamp", "dropper", "dispenser", "hopper",
            "torch", "daylight", "note_block", "bulb", "door", "rail", "sculk", "target", "lectern");
    private static final java.util.List<String> NOT_HOLDING = java.util.List.of("wire", "repeater", "comparator",
            "torch", "lever", "button", "plate", "slab", "stairs", "glass", "hopper", "rail", "carpet", "door", "sign",
            "frame", "leaves", "fence", "wall", "pane", "bars", "chest", "lectern", "sensor", "piston", "observer",
            "water", "lava");

    private record PortAt(int build, RedstoneComponent.Port port, BlockPos cell) {}

    private record Ghosts(java.util.Set<BlockPos> taken, java.util.Set<BlockPos> holding, java.util.Set<BlockPos> parts,
                          java.util.Set<BlockPos> dust) {}

    private void wireCommand(Minecraft client, Aim aim, VoiceCommand.Intent intent) {
        switch (intent.action()) {
            case WIRE_CLEAR -> {
                if (WIRES.isEmpty()) {
                    message(client, "No wires to remove");
                    return;
                }
                int count = WIRES.size();
                for (int id : WIRES) SchematicManager.remove(id);
                WIRES.clear();
                pendingWire = null;
                message(client, "Removed " + count + (count == 1 ? " wire" : " wires"));
            }
            case PORT_INFO -> {
                retarget(client, aim, true);
                if (activeComponent == null || activeComponent.safePorts().isEmpty() && activeComponent.safeSetup().isEmpty()) {
                    message(client, "No mapped ports for this blueprint");
                    return;
                }
                if (!activeComponent.safeSetup().isEmpty()) {
                    client.player.sendSystemMessage(Component.literal(activeComponent.title() + " set up:"));
                    for (String line : activeComponent.safeSetup()) client.player.sendSystemMessage(Component.literal(" • " + line));
                }
                client.player.sendSystemMessage(Component.literal(activeComponent.title() + " ports:"));
                for (var port : activeComponent.safePorts()) {
                    client.player.sendSystemMessage(Component.literal(" " + port.label()
                            + (port.description() == null ? "" : " — " + port.description())));
                }
                for (String line : activeComponent.safeSignals()) {
                    client.player.sendSystemMessage(Component.literal(" ▸ " + line));
                }
                portMarkers = true;
                message(client, "Ports listed in chat · green inputs, orange outputs");
            }
            case WIRE_START -> {
                var at = portNear(aim, null);
                if (at == null) {
                    message(client, "Aim at a port first; say \"show ports\" to see them");
                    return;
                }
                if (!joinable(client, at.port())) return;
                pendingWire = new PendingWire(at.build(), at.port());
                message(client, "Wire from " + at.port().label() + ". Aim where it should go and say \"to here\".");
            }
            case WIRE_END -> {
                if (pendingWire == null) {
                    message(client, "Aim at a port and say \"connect this port\" first");
                    return;
                }
                var build = SchematicManager.get(pendingWire.build());
                if (build == null || !build.isPresent()) {
                    pendingWire = null;
                    message(client, "That blueprint is gone");
                    return;
                }
                wire(client, aim, build, pendingWire.port());
            }
            default -> {
                retarget(client, aim, false);
                var build = activeLevel == aim.level() ? SchematicManager.get(activeId) : null;
                if (build == null || !build.isPresent() || activeComponent == null || activeComponent.safePorts().isEmpty()) {
                    message(client, "Show a circuit with ports first");
                    return;
                }
                var port = activeComponent.port(intent.name());
                if (port == null) {
                    boolean kind = intent.name().equals("input") || intent.name().equals("output");
                    message(client, kind && !activeComponent.portNames(intent.name()).isEmpty()
                            ? "Which " + intent.name() + "? Say one of " + activeComponent.portNames(intent.name())
                            : "No port " + intent.name().toUpperCase(java.util.Locale.ROOT) + " here. Ports: "
                            + activeComponent.portNames(null));
                    return;
                }
                wire(client, aim, build, port);
            }
        }
    }

    private static boolean joinable(Minecraft client, RedstoneComponent.Port port) {
        String join = port.joining();
        if (join.equals("none") || !port.input() && join.equals("beside")) {
            message(client, port.label() + " is not a wire joint"
                    + (port.description() == null ? "" : ": " + port.description()));
            return false;
        }
        return true;
    }

    /** The port of any shown circuit within a block of where the player aims. */
    private PortAt portNear(Aim aim, PortAt except) {
        var components = new java.util.HashMap<Integer, RedstoneComponent>();
        tracked.forEach((id, t) -> { if (t.component() != null) components.put(id, t.component()); });
        if (activeComponent != null && activeId >= 0) components.put(activeId, activeComponent);
        var spots = new java.util.ArrayList<BlockPos>();
        if (Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            spots.add(hit.getBlockPos());
        }
        if (aim.target() != null) spots.add(aim.target());
        PortAt best = null;
        int bestDistance = 2;
        for (var entry : components.entrySet()) {
            var build = SchematicManager.get(entry.getKey());
            if (build == null || !build.isPresent()) continue;
            for (var port : entry.getValue().safePorts()) {
                BlockPos cell = worldAnchor(build, port.position());
                if (except != null && except.build() == entry.getKey() && except.port().equals(port)) continue;
                for (BlockPos spot : spots) {
                    int d = Math.max(Math.abs(cell.getX() - spot.getX()), Math.max(Math.abs(cell.getY() - spot.getY()),
                            Math.abs(cell.getZ() - spot.getZ())));
                    if (d < bestDistance) {
                        bestDistance = d;
                        best = new PortAt(entry.getKey(), port, cell);
                    }
                }
            }
        }
        return best;
    }

    private void wire(Minecraft client, Aim aim, LoadedSchematic build, RedstoneComponent.Port port) {
        if (!joinable(client, port)) return;
        if (aim.target() == null) {
            message(client, "Aim at the spot for the other end of the wire");
            return;
        }
        var self = new PortAt(build.id(), port, worldAnchor(build, port.position()));
        var other = portNear(aim, self);
        if (other != null && other.build() == build.id()) other = null;
        BlockPos from, to;
        boolean lever = false, skip = false;
        int strength = 15;
        String far;
        if (other != null) {
            if (other.port().input() == port.input()) {
                message(client, "Join an output to an input; " + other.port().label() + " is also an "
                        + other.port().kind());
                return;
            }
            if (!joinable(client, other.port())) return;
            var out = port.input() ? other : self;
            var in = port.input() ? self : other;
            from = out.cell();
            skip = out.port().joining().equals("extend");
            strength = 13;
            to = inputCell(in, from);
            far = other.port().label() + " of the other circuit";
        } else if (port.input()) {
            to = inputCell(self, aim.target());
            from = aim.target();
            var aimed = Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                    ? client.level.getBlockState(hit.getBlockPos()) : null;
            String id = aimed == null ? "" : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(aimed.getBlock()).toString();
            lever = !(SWITCHES.contains(id) || id.endsWith("_button") || id.endsWith("_pressure_plate"));
            far = lever ? "a new lever here" : "this switch";
        } else {
            from = self.cell();
            skip = port.joining().equals("extend");
            strength = 13;
            to = aim.target();
            far = "here";
        }
        if (to == null) {
            message(client, "No free spot beside " + port.label() + " for the wire");
            return;
        }
        var driven = other != null ? (port.input() ? port : other.port()) : port.input() ? port : null;
        var ghosts = ghosts(client.level, from, to);
        var grid = grid(client.level, ghosts, from, to);
        var end = driven != null && driven.joining().equals("replace")
                ? WireRouter.end(cell(to), driven.drives(), cell(from), grid) : new WireRouter.End(cell(to), null);
        WireRouter.Route route;
        try {
            route = WireRouter.plan(cell(from), end.to(), end.via(), lever, skip, strength, grid);
        } catch (WireRouter.NoRoute e) {
            message(client, e.getMessage());
            return;
        }
        if (route.pieces().isEmpty()) {
            message(client, "Those are already next to each other");
            return;
        }
        String stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        String file = WIRE_FOLDER + "/wire-" + stamp + ".schem";
        try {
            WireRouter.writeSchem(route, "Wire " + port.name(), client.gameDirectory.toPath().resolve("schematics").resolve(file));
        } catch (java.io.IOException e) {
            LOG.warn("Could not write the wire", e);
            message(client, "Could not save the wire");
            return;
        }
        var corner = WireRouter.corner(route);
        BlockPos origin = new BlockPos(corner.x(), corner.y(), corner.z());
        String summary = "Wire " + port.name() + " → " + far + ": " + route.dust() + " dust"
                + (route.repeaters() > 0 ? ", " + route.repeaters() + (route.repeaters() == 1 ? " repeater" : " repeaters") : "")
                + (route.supports() > 0 ? ", " + route.supports() + " smooth stone" : "")
                + (port.input() && port.joining().equals("replace") && other == null ? ". It takes the " + (port.block() == null ? "port" : port.block().replace('_', ' ')) + "'s spot." : ".");
        busy = true;
        if (!BuildprintLibrary.load("buildprintvoice", file, new int[]{origin.getX(), origin.getY(), origin.getZ()}, id ->
                client.execute(() -> {
                    busy = false;
                    var wire = id < 0 ? null : SchematicManager.get(id);
                    if (wire == null) {
                        message(client, "BuildPrint could not show the wire");
                        return;
                    }
                    setAnchor(wire, BlockPos.ZERO, origin);
                    WIRES.add(id);
                    pendingWire = null;
                    message(client, summary);
                }))) {
            busy = false;
            message(client, "BuildPrint rejected the wire");
        }
    }

    /** Where a wire must end to drive an input: its own spot, or the free side of a piston nearest the wire. */
    private BlockPos inputCell(PortAt input, BlockPos toward) {
        if (!input.port().joining().equals("beside")) return input.cell();
        var level = Minecraft.getInstance().level;
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos next = input.cell().relative(side);
            String facing = input.port().facing();
            if (facing != null && side.getSerializedName().equals(facing)) continue;
            if (level != null && !level.getBlockState(next).isAir()) continue;
            double d = next.distSqr(toward);
            if (d < bestDistance) {
                bestDistance = d;
                best = next;
            }
        }
        return best;
    }

    private static WireRouter.Cell cell(BlockPos pos) {
        return new WireRouter.Cell(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Blocks of every shown blueprint (wires included) near the two ends, in world coordinates. */
    private static Ghosts ghosts(ClientLevel level, BlockPos a, BlockPos b) {
        String dimension = level.dimension().identifier().toString();
        int pad = 24;
        int minX = Math.min(a.getX(), b.getX()) - pad, maxX = Math.max(a.getX(), b.getX()) + pad;
        int minY = Math.min(a.getY(), b.getY()) - pad, maxY = Math.max(a.getY(), b.getY()) + pad;
        int minZ = Math.min(a.getZ(), b.getZ()) - pad, maxZ = Math.max(a.getZ(), b.getZ()) + pad;
        var taken = new java.util.HashSet<BlockPos>();
        var holding = new java.util.HashSet<BlockPos>();
        var parts = new java.util.HashSet<BlockPos>();
        var dust = new java.util.HashSet<BlockPos>();
        for (var build : SchematicManager.snapshot()) {
            if (!build.isPresent() || build.dimension() != null && !build.dimension().equals(dimension)) continue;
            var s = build.schematic();
            if ((long) s.width() * s.height() * s.length() > 400_000) continue;
            BlockPos c0 = worldAnchor(build, BlockPos.ZERO);
            BlockPos c1 = worldAnchor(build, new BlockPos(s.width() - 1, s.height() - 1, s.length() - 1));
            if (Math.max(c0.getX(), c1.getX()) < minX || Math.min(c0.getX(), c1.getX()) > maxX
                    || Math.max(c0.getY(), c1.getY()) < minY || Math.min(c0.getY(), c1.getY()) > maxY
                    || Math.max(c0.getZ(), c1.getZ()) < minZ || Math.min(c0.getZ(), c1.getZ()) > maxZ) continue;
            var blocks = s.blocks();
            for (int y = 0; y < s.height(); y++) {
                for (int z = 0; z < s.length(); z++) {
                    for (int x = 0; x < s.width(); x++) {
                        var state = blocks.get(x, y, z);
                        if (state == null || state.isAir() || state.isVoid()) continue;
                        BlockPos world = worldAnchor(build, new BlockPos(x, y, z));
                        taken.add(world);
                        String id = state.id();
                        if (NOT_HOLDING.stream().noneMatch(id::contains)) holding.add(world);
                        if (PART_WORDS.stream().anyMatch(id::contains)) parts.add(world);
                        if (id.contains("redstone_wire")) dust.add(world);
                    }
                }
            }
        }
        return new Ghosts(taken, holding, parts, dust);
    }

    private static WireRouter.Grid grid(ClientLevel level, Ghosts ghosts, BlockPos from, BlockPos to) {
        return new WireRouter.Grid() {
            @Override
            public boolean open(WireRouter.Cell cell) {
                BlockPos pos = new BlockPos(cell.x(), cell.y(), cell.z());
                if (level.isOutsideBuildHeight(pos) || ghosts.taken().contains(pos)) return false;
                var state = level.getBlockState(pos);
                if (!state.isAir() && !(state.canBeReplaced() && state.getFluidState().isEmpty())) return false;
                if (WireRouter.touchesDust(cell, c -> {
                    BlockPos p = new BlockPos(c.x(), c.y(), c.z());
                    return ghosts.dust().contains(p) && !p.equals(from) && !p.equals(to);
                })) return false;
                if (near(pos, from) || near(pos, to)) return true;
                for (var side : net.minecraft.core.Direction.values()) {
                    if (ghosts.parts().contains(pos.relative(side))) return false;
                }
                return true;
            }

            @Override
            public boolean holds(WireRouter.Cell cell) {
                BlockPos pos = new BlockPos(cell.x(), cell.y(), cell.z());
                return ghosts.holding().contains(pos) || level.getBlockState(pos).isFaceSturdy(level, pos, net.minecraft.core.Direction.UP);
            }

            @Override
            public boolean room(WireRouter.Cell cell) {
                BlockPos pos = new BlockPos(cell.x(), cell.y(), cell.z());
                if (level.isOutsideBuildHeight(pos) || ghosts.taken().contains(pos)) return false;
                var state = level.getBlockState(pos);
                return state.isAir() || state.canBeReplaced() && state.getFluidState().isEmpty();
            }
        };
    }

    private static boolean near(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) <= 1 && Math.abs(a.getY() - b.getY()) <= 1 && Math.abs(a.getZ() - b.getZ()) <= 1;
    }

    private void drawPorts(Minecraft client, LoadedSchematic build) {
        for (var port : activeComponent.safePorts()) {
            BlockPos point = worldAnchor(build, port.position());
            var marker = new net.minecraft.core.particles.DustParticleOptions(
                    port.input() ? 0x54E695 : 0xFF9C49, 1.5f);
            client.level.addParticle(marker, point.getX() + 0.5, point.getY() + 1.15, point.getZ() + 0.5, 0, 0, 0);
        }
    }

    private static void axiom(Minecraft client, String action, String done) {
        if (!AxiomBridge.installed()) {
            message(client, "Axiom is not installed");
            return;
        }
        message(client, switch (AxiomBridge.action(action)) {
            case DONE -> done;
            case NOTHING -> "Axiom had nothing to " + action.toLowerCase(java.util.Locale.ROOT).replace("_placement", "").replace('_', ' ')
                    + (action.equals("ENTER") ? " (confirm)" : "");
            case MISSING -> "This Axiom version doesn't let voice do that";
        });
    }

    /** Run a BuildPrint quick action. want: 1 = make it on, 0 = make it off, -1 = just run it. */
    private static void runQuick(Minecraft client, String id, int want) {
        if (id.equals("hide_all") && want >= 0) {
            boolean hide = want == 1;
            if (LoadedSchematic.allHidden() == hide) {
                message(client, "All builds are already " + (hide ? "hidden" : "shown"));
            } else {
                LoadedSchematic.setAllHidden(hide);
                message(client, hide ? "All builds hidden" : "All builds shown");
            }
            return;
        }
        var entry = BuildprintQuickActions.entry(id);
        if (entry == null) {
            message(client, "This BuildPrint version has no " + id.replace('_', ' '));
            return;
        }
        String label = Component.translatable(entry.labelKey()).getString();
        if (want >= 0 && entry.on() != null) {
            boolean on = entry.on().getAsBoolean();
            if (on == (want == 1)) {
                message(client, label + " is already " + (on ? "on" : "off"));
                return;
            }
        }
        entry.run().run();
        if (entry.on() != null && client.gui.screen() == null) {
            message(client, label + (entry.on().getAsBoolean() ? " on" : " off"));
        }
    }

    /**
     * Point the voice commands at the build the player means: the one under the crosshair
     * (when {@code useAim}), else the one they stand in, else keep the last one.
     */
    private void retarget(Minecraft client, Aim aim, boolean useAim) {
        LoadedSchematic pick = null;
        if (useAim && client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            pick = buildAt(aim.level(), hit.getBlockPos());
        }
        if (pick == null && useAim && aim.target() != null) pick = buildAt(aim.level(), aim.target());
        if (pick == null) pick = buildAt(aim.level(), aim.player());
        if (pick == null || (pick.id() == activeId && activeLevel == aim.level())) return;
        if (activeId >= 0 && activeLevel == aim.level()) {
            tracked.put(activeId, new Tracked(activeAnchor, activeComponent, activeEntry));
        }
        var known = tracked.get(pick.id());
        activeId = pick.id();
        activeLevel = aim.level();
        activeAnchor = known != null ? known.anchor() : occupiedAnchor(pick);
        activeComponent = known != null ? known.component() : null;
        activeEntry = known != null ? known.entry() : null;
        portMarkers = false;
        message(client, "Using " + pick.displayName());
    }

    private static LoadedSchematic buildAt(ClientLevel level, BlockPos pos) {
        String dimension = level.dimension().identifier().toString();
        LoadedSchematic best = null;
        long bestVolume = Long.MAX_VALUE;
        for (var build : SchematicManager.snapshot()) {
            if (!build.isPresent() || WIRES.contains(build.id())) continue;
            if (build.dimension() != null && !build.dimension().equals(dimension)) continue;
            var s = build.schematic();
            BlockPos a = worldAnchor(build, BlockPos.ZERO);
            BlockPos b = worldAnchor(build, new BlockPos(s.width() - 1, s.height() - 1, s.length() - 1));
            if (pos.getX() < Math.min(a.getX(), b.getX()) || pos.getX() > Math.max(a.getX(), b.getX())
                    || pos.getY() < Math.min(a.getY(), b.getY()) || pos.getY() > Math.max(a.getY(), b.getY())
                    || pos.getZ() < Math.min(a.getZ(), b.getZ()) || pos.getZ() > Math.max(a.getZ(), b.getZ())) continue;
            long volume = (long) s.width() * s.height() * s.length();
            if (volume < bestVolume) {
                best = build;
                bestVolume = volume;
            }
        }
        return best;
    }

    static BlockPos occupiedAnchor(LoadedSchematic build) {
        var schematic = build.schematic();
        int[] bounds = schematic.blocks().nonAirBounds();
        if (bounds == null) return new BlockPos((schematic.width() - 1) / 2, 0, (schematic.length() - 1) / 2);
        return new BlockPos((bounds[0] + bounds[3] - 1) / 2, bounds[1], (bounds[2] + bounds[5] - 1) / 2);
    }

    static BlockPos worldAnchor(LoadedSchematic build, BlockPos anchor) {
        var schematic = build.schematic();
        var result = new BlockPos.MutableBlockPos();
        PlacementTransform.worldPos(build.placement(), anchor.getX(), anchor.getY(), anchor.getZ(),
                schematic.width(), schematic.length(), result);
        return result.immutable();
    }

    private static void setAnchor(LoadedSchematic build, BlockPos local, BlockPos world) {
        BlockPos shift = world.subtract(worldAnchor(build, local));
        var placement = build.placement();
        placement.setOrigin(placement.originX + shift.getX(), placement.originY + shift.getY(), placement.originZ + shift.getZ());
    }

    static String transcribe(byte[] data) {
        return SpeechWorker.recognize(data).join();
    }

    static Path helperDirectory() {
        String helper = System.getProperty("buildprintvoice.helper", System.getenv("BUILDPRINT_VOICE_HOME"));
        if (helper == null) {
            Path config = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("buildprintvoice-helper.txt");
            try {
                if (Files.isRegularFile(config)) helper = Files.readString(config).strip();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not read " + config, e);
            }
        }
        if (helper == null) throw new IllegalStateException("Set -Dbuildprintvoice.helper to the helper directory");
        return Path.of(helper);
    }

    private final class Recording {
        private final TargetDataLine line;
        private final Aim aim;
        private volatile Aim currentAim;
        private volatile boolean stopped;
        private final java.util.concurrent.atomic.AtomicInteger pending = new java.util.concurrent.atomic.AtomicInteger();

        private Recording(Minecraft client, Aim aim) throws LineUnavailableException {
            this.aim = aim;
            currentAim = aim;
            line = AudioSystem.getTargetDataLine(FORMAT);
            line.open(FORMAT);
            line.start();
            Thread.ofPlatform().daemon().name("BuildPrint microphone").start(() -> capture(client));
        }

        private void capture(Minecraft client) {
            var phrases = new SpeechPhrases(bytes -> {
                Aim phraseAim = currentAim;
                if (pending.incrementAndGet() > 8) {
                    pending.decrementAndGet();
                    return;
                }
                SpeechWorker.recognize(bytes).whenComplete((text, failure) -> client.execute(() -> {
                    pending.decrementAndGet();
                    if (recording != this || client.level != aim.level()) return;
                    Screen screen = client.gui.screen();
                    if (screen != null && !(screen instanceof BlueprintBook)) return;
                    if (failure != null) {
                        LOG.warn("Transcription failed", failure);
                        message(client, "Transcription failed. See latest.log.");
                    } else if (!text.isBlank()) {
                        execute(client, screen instanceof BlueprintBook ? bookAim : phraseAim, text);
                    }
                }));
            });
            byte[] frame = new byte[SpeechPhrases.FRAME_BYTES];
            try (line) {
                while (!stopped) {
                    int size = line.read(frame, 0, frame.length);
                    if (size == frame.length) phrases.accept(frame);
                }
            } catch (RuntimeException e) {
                if (!stopped) LOG.warn("Microphone capture failed", e);
            } finally {
                phrases.finish();
            }
        }

        private void updateAim(Aim latest) {
            if (!stopped && latest != null) currentAim = latest;
        }

        private void stop() {
            stopped = true;
        }
    }
}
