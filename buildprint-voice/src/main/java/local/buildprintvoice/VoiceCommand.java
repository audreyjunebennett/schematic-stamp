package local.buildprintvoice;

import java.util.Locale;
import java.util.regex.Pattern;

final class VoiceCommand {
    enum Action { SHOW, MOVE, ROTATE, REMOVE, PASTE, HELP, NEXT, PREVIOUS, BOAT_SLOT, CHOOSE, CHOOSE_NAME, CLOSE, SHOW_PORTS, HIDE_PORTS, PORT_INFO, WIRE, WIRE_START, WIRE_END, WIRE_CLEAR, NAME, CLEAR_NAME, FAVORITE, UNFAVORITE, FAVORITES, HISTORY, RECALL, SCREENSHOT, EXPORT, UNSUPPORTED_AXIS, UNDO, REDO, CANCEL_PASTE, FLIP, LOCK, UNLOCK, QUICK, AXIOM, AXIOM_EDITOR, UNKNOWN }

    /** BuildPrint quick action ids, matched by spoken name. amount: 1 = on, 0 = off, -1 = toggle/run. */
    private static final java.util.List<String[]> QUICK = java.util.List.of(
            new String[]{"assist", "easy ?place|easy placing|placing help"},
            new String[]{"destroy", "easy ?break|easy breaking"},
            new String[]{"printer", "(?:the )?printer"},
            new String[]{"layers", "(?:the )?layers?(?: view| mode)?"},
            new String[]{"hud", "(?:the )?(?:status panel|hud)"},
            new String[]{"focus_held", "(?:only )?(?:the )?block in (?:my )?hand"});
    private static final String SWITCH_ON = "(?:turn on|switch on|enable|start|use)";
    private static final String SWITCH_OFF = "(?:turn off|switch off|disable|stop)";

    record Intent(Action action, String name, int amount, boolean onWater) {
        Intent(Action action, String name, int amount) {
            this(action, name, amount, false);
        }

        Intent(Action action) {
            this(action, "", 0);
        }
    }

    private static final String TARGET = "(?: it| this| the blueprint| the preview| blueprint| preview)?";
    private static final String HERE = "(?:here(?: where (?:i am|i'm) looking)?|at (?:this|that) spot|where (?:i am|i'm) looking)";
    private static final String DIRECTION = "(left|right|clockwise|counterclockwise|counter clockwise|anticlockwise|anti clockwise)";
    private static final String DEGREES = "(90|180|270|ninety|one hundred eighty|one hundred and eighty|two hundred seventy|two hundred and seventy)(?: ?degrees?|°)?";
    private static final Pattern SHOW = Pattern.compile(
            "^(?:show(?: me)?|preview|place|put|load) (?:a blueprint of |the blueprint for |the blueprint of |the )?(.+?)(?: " + HERE + ")?$");
    private static final Pattern MOVE = Pattern.compile(
            "^(?:move|reposition)" + TARGET + "(?: (?:to )?" + HERE + ")?$");
    private static final Pattern VERTICAL_MOVE = Pattern.compile(
            "^(?:move|reposition)" + TARGET + " (up|down)(?: by)?(?: ([a-z0-9 -]+?))?(?: blocks?)?$");
    private static final java.util.List<String> COUNT_WORDS = java.util.List.of("zero", "one", "two", "three",
            "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
            "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen");
    private static final java.util.List<String> TENS_WORDS = java.util.List.of("", "", "twenty", "thirty",
            "forty", "fifty", "sixty", "seventy", "eighty", "ninety");
    private static final Pattern ROTATE = Pattern.compile(
            "^(?:turn|rotate)" + TARGET + "(?: " + DIRECTION + ")?(?: " + DEGREES + ")?(?: " + DIRECTION + ")?(?: (?:around|about|on) (?:the )?([xyz])(?:[- ]axis)?)?$");
    private static final Pattern REMOVE = Pattern.compile("^(?:remove|unload|clear|dismiss)" + TARGET + "$");
    private static final Pattern PASTE = Pattern.compile("^(?:make (?:it|this|the blueprint) real|paste" + TARGET + ")$");
    private static final Pattern HELP = Pattern.compile("^(?:(?:show |give |get )?(?:me )?(?:the )?help(?: me)?(?: page| menu)?|(?:show |list )?(?:the |all )?(?:voice )?commands|what (?:can|do) i say|what are the commands|how does this work)$");

    private static final java.util.List<String> SLOT_WORDS = java.util.List.of("", "one", "two", "three", "four",
            "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve");
    private static final Pattern FILLER_START = Pattern.compile(
            "^(?:(?:um+|uh+|er+|okay|ok|hey|so|now|and|then|alright|all right|can you|could you|would you|please|i want to|i'd like to|let's|go ahead and) )+");
    private static final Pattern FILLER_END = Pattern.compile("(?: (?:please|now|for me|thanks|thank you|okay|ok))+$");
    private static final String SLOT = "([1-9]|1[0-2]|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)";
    private static final Pattern SELECTION = Pattern.compile("^(?:choose|select|pick) (?:option )?" + SLOT + "$");
    private static final Pattern BOAT_SLOT = Pattern.compile("^(?:show(?: me)?|preview|place|choose|select|pick) "
            + "(?:the )?boat (?:number |option )?" + SLOT + "(?: " + HERE + ")?$");

    private static int slotNumber(String slot) {
        int index = SLOT_WORDS.indexOf(slot);
        return index < 0 ? Integer.parseInt(slot) : index;
    }

    private static int blockCount(String text) {
        if (text == null) return 1;
        if (text.matches("[1-9][0-9]{0,3}")) return Integer.parseInt(text);
        text = switch (text) {
            case "won", "a" -> "one";
            case "to", "too" -> "two";
            case "for", "fore" -> "four";
            default -> text;
        };
        int count = COUNT_WORDS.indexOf(text);
        if (count >= 0) return count;
        var parts = text.split("[ -]", -1);
        int tens = TENS_WORDS.indexOf(parts[0]);
        if (tens < 2 || parts.length > 2) return 0;
        if (parts.length == 1) return tens * 10;
        int units = COUNT_WORDS.indexOf(parts[1]);
        return units > 0 && units < 10 ? tens * 10 + units : 0;
    }

    private static String FILLER_FULL(String text) {
        String previous;
        do {
            previous = text;
            text = FILLER_START.matcher(text).replaceFirst("");
            text = FILLER_END.matcher(text).replaceFirst("").strip();
        } while (!text.equals(previous));
        return text;
    }

    private static final String SPOT = "(?:" + HERE + "|there|this switch|this lever|this button|this|that"
            + "|this port|that port|this input|that input|this output|that output|this spot|that spot)";
    private static final Pattern WIRE_RUN = Pattern.compile(
            "^(?:run|route|bring|take|wire|connect|hook up|link) (?:a wire from |a line from |the wire from )?(.+?) "
                    + "(?:over |up |down |across )?(?:to|into|with) " + SPOT + "$");
    private static final Pattern WIRE_HERE = Pattern.compile("^(?:connect|wire|hook up|link) (.+?) here$");
    private static final Pattern WIRE_START = Pattern.compile(
            "^(?:connect|wire|hook up|link|start a wire (?:from|at)|run a wire from) (?:this|that) (?:port|pin|input|output)"
                    + "|start (?:a |the )?wire(?: here)?$");
    private static final Pattern WIRE_END = Pattern.compile(
            "^(?:(?:connect|run|wire|hook|link|take|bring)(?: it| that)?(?: up)? )?(?:to|into) " + SPOT
                    + "|(?:connect|finish)(?: it| that| the wire)? here|finish (?:the )?wire(?: here)?$");
    private static final Pattern WIRE_CLEAR = Pattern.compile(
            "^(?:remove|clear|delete|hide) (?:the |all |all the |those |these |my )?(?:wires?|lines?|wiring)$");
    private static final Pattern PORT_INFO = Pattern.compile(
            "^(?:(?:list|read|describe|explain|tell me)(?: me)? (?:the |its |all )?(?:ports|inputs and outputs|signals)"
                    + "|what (?:are|is) (?:the |its )?(?:ports|inputs|outputs|inputs and outputs|signals)"
                    + "|(?:how|what) does (?:it|this|this circuit) (?:work|do)"
                    + "|how do (?:i|you|we) (?:set (?:it|this) up|set up (?:it|this)|load (?:it|this))"
                    + "|(?:show|read|list|what are) (?:me )?(?:the |its )?setup(?: steps)?|what does (?:it|this) need)$");
    private static final java.util.Map<String, String> LETTERS = java.util.Map.ofEntries(
            java.util.Map.entry("ay", "a"), java.util.Map.entry("eh", "a"), java.util.Map.entry("bee", "b"),
            java.util.Map.entry("be", "b"), java.util.Map.entry("see", "c"), java.util.Map.entry("sea", "c"),
            java.util.Map.entry("dee", "d"), java.util.Map.entry("ee", "e"), java.util.Map.entry("eff", "f"),
            java.util.Map.entry("gee", "g"), java.util.Map.entry("el", "l"), java.util.Map.entry("pea", "p"),
            java.util.Map.entry("pee", "p"), java.util.Map.entry("cue", "q"), java.util.Map.entry("queue", "q"),
            java.util.Map.entry("kyu", "q"), java.util.Map.entry("are", "r"), java.util.Map.entry("our", "r"),
            java.util.Map.entry("ess", "s"), java.util.Map.entry("tee", "t"), java.util.Map.entry("tea", "t"));

    /** "the switch" -> input, "the lamp" -> output, "port bee" -> b, "p one" -> p1; null if not a port. */
    static String portSpec(String spoken) {
        String s = spoken.strip().replaceFirst("^(?:the|its|this|that) ", "");
        if (s.matches("(?:power|switch|lever|button|signal|input|in|power source|redstone|trigger)")) return "input";
        if (s.matches("(?:output|out|lamp|light|result|piston)")) return "output";
        s = s.replaceFirst("^(?:port|pin|input|output|letter) ", "");
        String[] words = s.split(" ");
        if (words.length > 2) return null;
        String letter = LETTERS.getOrDefault(words[0], words[0]);
        if (!letter.matches("[a-z]")) return null;
        if (words.length == 1) return letter;
        int index = SLOT_WORDS.indexOf(words[1]);
        String digit = index > 0 ? String.valueOf(index) : words[1];
        return digit.matches("[1-9]") ? letter + digit : null;
    }

    private static Intent parseWire(String text) {
        if (WIRE_CLEAR.matcher(text).matches()) return new Intent(Action.WIRE_CLEAR);
        if (PORT_INFO.matcher(text).matches()) return new Intent(Action.PORT_INFO);
        if (WIRE_START.matcher(text).matches()) return new Intent(Action.WIRE_START);
        if (WIRE_END.matcher(text).matches()) return new Intent(Action.WIRE_END);
        for (Pattern p : new Pattern[]{WIRE_RUN, WIRE_HERE}) {
            var m = p.matcher(text);
            if (m.matches()) {
                String port = portSpec(m.group(1));
                if (port != null) return new Intent(Action.WIRE, port, 0);
                if (m.group(1).matches("(?:it|that|this|this port|that port)")) return new Intent(Action.WIRE_END);
            }
        }
        return null;
    }

    private static Intent parseBuildprint(String text) {
        String it = "(?: it| that| this| the blueprint| the build)?";
        // amount 1 = the user named the BuildPrint paste explicitly
        if (text.matches("undo (?:the |that |last |the last )?paste")) return new Intent(Action.UNDO, "", 1);
        if (text.matches("undo" + it + "|undo the last thing|take (?:it|that) back")) return new Intent(Action.UNDO);
        if (text.matches("redo" + it + "|redo the last thing")) return new Intent(Action.REDO);
        String sel = "(?: it| that| this| the selection| (?:the )?selected blocks| those blocks)?";
        if (text.matches("copy" + sel)) return new Intent(Action.AXIOM, "COPY", 0);
        if (text.matches("cut" + sel)) return new Intent(Action.AXIOM, "CUT", 0);
        if (text.matches("(?:delete|erase)" + sel)) return new Intent(Action.AXIOM, "DELETE", 0);
        if (text.matches("(?:duplicate|clone)" + sel)) return new Intent(Action.AXIOM, "DUPLICATE", 0);
        // amount 1 = also fine for BuildPrint when Axiom is missing or its editor is closed
        if (text.matches("paste(?: it| that| the copy| the clipboard| the selection)?")) return new Intent(Action.AXIOM, "PASTE", 1);
        if (text.matches("(?:rotate|turn) (?:the )?(?:selection|clipboard|copy|placement)")) return new Intent(Action.AXIOM, "ROTATE_PLACEMENT", 0);
        if (text.matches("(?:flip|mirror) (?:the )?(?:selection|clipboard|copy|placement)")) return new Intent(Action.AXIOM, "FLIP_PLACEMENT", 0);
        if (text.matches("confirm(?: it| that)?|apply(?: it| that)?|accept(?: it| that)?")) return new Intent(Action.AXIOM, "ENTER", 0);
        if (text.matches("deselect(?: all| everything)?|clear (?:the )?selection")) return new Intent(Action.AXIOM, "ESCAPE", 0);
        if (text.matches("open (?:the )?axiom(?: editor)?|open the editor|show (?:the )?axiom(?: editor)?")) return new Intent(Action.AXIOM_EDITOR, "", 1);
        if (text.matches("close (?:the )?axiom(?: editor)?|close the editor|exit (?:the )?(?:axiom )?editor|leave (?:the )?(?:axiom )?editor")) return new Intent(Action.AXIOM_EDITOR, "", 0);
        if (text.matches("toggle (?:the )?(?:axiom )?editor")) return new Intent(Action.AXIOM_EDITOR, "", -1);
        if (text.matches("(?:stop|cancel|abort) (?:the )?(?:paste|pasting)|stop pasting")) return new Intent(Action.CANCEL_PASTE);
        if (text.matches("(?:flip|mirror)" + it)) return new Intent(Action.FLIP);
        if (text.matches("lock" + it + "(?: in place)?")) return new Intent(Action.LOCK);
        if (text.matches("unlock" + it)) return new Intent(Action.UNLOCK);
        if (text.matches("(?:hide|turn off) (?:all|all (?:the )?builds|all (?:the )?blueprints|everything)")) return new Intent(Action.QUICK, "hide_all", 1);
        if (text.matches("(?:show|turn on) (?:all|all (?:the )?builds|all (?:the )?blueprints|everything)")) return new Intent(Action.QUICK, "hide_all", 0);
        if (text.matches("(?:hide|show|unhide) (?:this|that|the) (?:build|blueprint)(?: i'm in| i am in)?")) return new Intent(Action.QUICK, "hide_here", -1);
        if (text.matches("(?:go |move )?(?:up a layer|layer up|next layer|one layer up)")) return new Intent(Action.QUICK, "slice_up", -1);
        if (text.matches("(?:go |move )?(?:down a layer|layer down|one layer down)")) return new Intent(Action.QUICK, "slice_down", -1);
        if (text.matches("(?:change|cycle|switch)(?: the)? (?:view )?filter|next (?:view )?filter")) return new Intent(Action.QUICK, "show_filter", -1);
        if (text.matches("open (?:the )?(?:buildprint )?menu|(?:show |open )?(?:the )?buildprint menu")) return new Intent(Action.QUICK, "menu", -1);
        if (text.matches("open (?:the )?(?:buildprint )?settings")) return new Intent(Action.QUICK, "settings", -1);
        if (text.matches("(?:open |close |toggle )?(?:the )?(?:buildprint )?selection editor|(?:open|close) (?:the )?buildprint editor")) return new Intent(Action.QUICK, "editor", -1);
        if (text.matches("(?:take|get|gather|grab) (?:the )?(?:gather list |materials |blocks |stuff )?from (?:the )?chests")) return new Intent(Action.QUICK, "take_from_chests", -1);
        for (String[] q : QUICK) {
            String name = "(?:" + q[1] + ")";
            if (text.matches(SWITCH_ON + " " + name + "|" + name + " on")) return new Intent(Action.QUICK, q[0], 1);
            if (text.matches(SWITCH_OFF + " " + name + "|" + name + " off")) return new Intent(Action.QUICK, q[0], 0);
            if (text.matches("toggle " + name)) return new Intent(Action.QUICK, q[0], -1);
        }
        return null;
    }

    static Intent parse(String instruction) {
        String text = instruction.toLowerCase(Locale.ROOT).strip().replace("\uFEFF", "")
                .replace('\u2019', '\'').replaceAll("[,;!?]+", " ")
                .strip().replaceFirst("[.]+$", "").replaceAll("\\s+", " ").strip()
                ;
        text = FILLER_FULL(text);
        text = text.replaceFirst("^(?:showboat|shoboat|showbo|shobo) ", "show boat ");
        text = text.replaceFirst("^((?:preview|show|place|load) (?:the )?)bow ", "$1boat ");
        String waterSuffix = " on water";
        if (text.endsWith(" on the water")) waterSuffix = " on the water";
        if (text.endsWith(waterSuffix)) {
            String phrase = text.substring(0, text.length() - waterSuffix.length());
            var intent = parse(phrase);
            return switch (intent.action()) {
                case SHOW, BOAT_SLOT -> new Intent(intent.action(), intent.name(), intent.amount(), true);
                case MOVE -> intent.amount() == 0 ? new Intent(Action.MOVE, "", 0, true) : new Intent(Action.UNKNOWN);
                default -> new Intent(Action.UNKNOWN);
            };
        }
        text = text.replaceFirst("^((?:choose|select|pick|show(?: me)?|preview|place) (?:the )?(?:boat )?(?:option |number )?)(?:to|too)$", "$1two")
                .replaceFirst("^((?:choose|select|pick|show(?: me)?|preview|place) (?:the )?(?:boat )?(?:option |number )?)(?:for|fore)$", "$1four")
                .replaceFirst("^((?:choose|select|pick|show(?: me)?|preview|place) (?:the )?(?:boat )?(?:option |number )?)won$", "$1one")
                .replaceFirst("^(?:option|number) ", "choose option ")
                .replaceFirst("^(?:choose|select|pick) (?:the )?number ", "choose option ");
        var quick = parseBuildprint(text);
        if (quick != null) return quick;
        var wire = parseWire(text);
        if (wire != null) return wire;
        if (text.matches("(?:go (?:to )?(?:the )?)?next(?: page| one)?|(?:turn|flip)(?: the)? page|page (?:forward|down)|forward|more"))
            return new Intent(Action.NEXT);
        if (text.matches("(?:go (?:to )?(?:the )?)?(?:previous|back|last)(?: page| one)?|go back|page (?:back|up)"))
            return new Intent(Action.PREVIOUS);
        if (text.matches("(?:close|exit|shut)(?: (?:the )?(?:book|menu))?|cancel|never ?mind|done|that's all"))
            return new Intent(Action.CLOSE);
        var boatSlot = BOAT_SLOT.matcher(text);
        if (boatSlot.matches()) return new Intent(Action.BOAT_SLOT, "boats", slotNumber(boatSlot.group(1)));
        var selection = SELECTION.matcher(text);
        if (selection.matches()) return new Intent(Action.CHOOSE, "", slotNumber(selection.group(1)));
        if (text.startsWith("choose ") || text.startsWith("select ") || text.startsWith("pick ")) {
            String name = text.substring(text.indexOf(' ') + 1);
            if (!name.startsWith("option ")) return new Intent(Action.CHOOSE_NAME, name, 0);
        }
        if (text.matches("(?:(?:take|capture|save) (?:a )?)?(?:snapshot|screenshot)(?: of (?:this|the blueprint))?")) {
            return new Intent(Action.SCREENSHOT);
        }
        var export = Pattern.compile("^(?:save|export) (?:a )?(?:schematic snapshot|blueprint snapshot|this blueprint)(?: as (.+))?$").matcher(text);
        if (export.matches()) return new Intent(Action.EXPORT, export.group(1) == null ? "" : export.group(1), 0);
        if (text.matches("(?:show(?: me)?|open) (?:my )?favou?rites")) return new Intent(Action.FAVORITES);
        if (text.matches("(?:show(?: me)?|open) (?:my )?(?:placement history|blueprint history|history|recent blueprints)")) return new Intent(Action.HISTORY);
        if (text.matches("(?:recall|preview|show) (?:my |the )?last (?:blueprint|placement)(?: here)?")) return new Intent(Action.RECALL);
        if (text.matches("(?:favorite|favourite|save)(?: this| it| this blueprint| the blueprint)(?: to (?:my )?favou?rites)?")) return new Intent(Action.FAVORITE);
        if (text.matches("(?:unfavorite|unfavourite)(?: this| it| this blueprint| the blueprint)")) return new Intent(Action.UNFAVORITE);
        if (text.matches("(?:clear|remove) (?:the |this )?nickname")) return new Intent(Action.CLEAR_NAME);
        var naming = Pattern.compile("^(?:call|name|nickname) (?:this blueprint|the blueprint|this|it) (.+)$").matcher(text);
        if (naming.matches()) return new Intent(Action.NAME, naming.group(1), 0);
        if (text.equals("show ports") || text.equals("show the ports")) return new Intent(Action.SHOW_PORTS);
        if (text.equals("hide ports") || text.equals("hide the ports")) return new Intent(Action.HIDE_PORTS);
        if (HELP.matcher(text).matches()) return new Intent(Action.HELP);
        var vertical = VERTICAL_MOVE.matcher(text);
        if (vertical.matches()) {
            int blocks = blockCount(vertical.group(2));
            if (blocks <= 0) return new Intent(Action.UNKNOWN);
            return new Intent(Action.MOVE, "", vertical.group(1).equals("up") ? blocks : -blocks);
        }
        if (MOVE.matcher(text).matches()) return new Intent(Action.MOVE);
        if (REMOVE.matcher(text).matches()) return new Intent(Action.REMOVE);
        if (PASTE.matcher(text).matches()) return new Intent(Action.PASTE);
        var rotate = ROTATE.matcher(text);
        if (rotate.matches()) {
            if (rotate.group(1) != null && rotate.group(3) != null) return new Intent(Action.UNKNOWN);
            String axis = rotate.group(4);
            if (axis != null && !axis.equals("y")) return new Intent(Action.UNSUPPORTED_AXIS);
            int degrees = switch (rotate.group(2) == null ? "" : rotate.group(2)) {
                case "180", "one hundred eighty", "one hundred and eighty" -> 180;
                case "270", "two hundred seventy", "two hundred and seventy" -> 270;
                default -> 90;
            };
            String direction = rotate.group(1) == null ? rotate.group(3) : rotate.group(1);
            if (direction != null && !direction.equals("right") && !direction.equals("clockwise")) {
                degrees = 360 - degrees;
            }
            return new Intent(Action.ROTATE, "", degrees);
        }
        var show = SHOW.matcher(text);
        if (show.matches()) return new Intent(Action.SHOW, show.group(1), 0);
        return new Intent(Action.UNKNOWN);
    }
}
