package local.buildprintvoice;

import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/**
 * Reaches into Axiom (when installed) to run the same actions its keybinds run.
 * Axiom's internals are not a public API, so everything is looked up by reflection and
 * every failure turns into a "not available" answer instead of a crash.
 */
final class AxiomBridge {
    private static final Logger LOG = LoggerFactory.getLogger("buildprintvoice");

    enum Result { DONE, NOTHING, MISSING }

    private static boolean looked;
    private static Class<?> userAction;
    private static Method call;
    private static Method editorEnabled;
    private static Method editorActive;
    private static Method editorToggle;

    private AxiomBridge() {}

    static boolean installed() {
        return FabricLoader.getInstance().isModLoaded("axiom");
    }

    private static synchronized void lookUp() {
        if (looked) return;
        looked = true;
        if (!installed()) return;
        try {
            userAction = Class.forName("com.moulberry.axiom.UserAction");
            call = userAction.getMethod("call", Object.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Axiom actions not reachable from voice: {}", e.toString());
            userAction = null;
        }
        try {
            Class<?> editor = Class.forName("com.moulberry.axiom.editor.EditorUI");
            editorEnabled = editor.getMethod("isEnabled");
            editorActive = editor.getMethod("isActive");
            editorToggle = editor.getMethod("toggleEnabled");
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Axiom editor not reachable from voice: {}", e.toString());
            editorToggle = null;
        }
    }

    /** Run one of Axiom's actions by its name: UNDO, REDO, COPY, CUT, PASTE, DELETE, DUPLICATE, ENTER, ESCAPE, ROTATE_PLACEMENT, FLIP_PLACEMENT. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Result action(String name) {
        lookUp();
        if (userAction == null) return Result.MISSING;
        try {
            Object action = Enum.valueOf((Class) userAction, name);
            Object result = call.invoke(action, (Object) null);
            return result != null && "NOT_HANDLED".equals(((Enum<?>) result).name()) ? Result.NOTHING : Result.DONE;
        } catch (IllegalArgumentException e) {
            return Result.MISSING;
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Axiom action {} failed", name, e);
            return Result.MISSING;
        }
    }

    /** True when Axiom's editor screen is open. */
    static boolean editorOpen() {
        lookUp();
        if (editorActive == null) return false;
        try {
            return (boolean) editorActive.invoke(null) || (boolean) editorEnabled.invoke(null);
        } catch (ReflectiveOperationException | LinkageError e) {
            return false;
        }
    }

    /** want: 1 open, 0 close, -1 toggle. */
    static Result editor(int want) {
        lookUp();
        if (editorToggle == null) return Result.MISSING;
        try {
            boolean open = (boolean) editorEnabled.invoke(null);
            if (want >= 0 && open == (want == 1)) return Result.NOTHING;
            editorToggle.invoke(null);
            return Result.DONE;
        } catch (ReflectiveOperationException | LinkageError e) {
            LOG.warn("Axiom editor toggle failed", e);
            return Result.MISSING;
        }
    }
}
