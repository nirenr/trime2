package com.osfans.trime.theme;

import com.osfans.trime.KeyboardState;
import com.androlua.LuaApplication;
import com.osfans.trime.core.RimeConfig;
import com.osfans.trime.editor.SchemaDocument;
import java.io.File;
import java.io.IOException;
import org.luaj.LuaValue;

/** The default-layout ordering shared by the IME and settings summaries. */
public final class KeyboardResolver {
    public static final class Result {
        public final String id;
        public final boolean automatic;
        private Result(String id, boolean automatic) { this.id = id; this.automatic = automatic; }
    }
    private KeyboardResolver() {}
    public static boolean exists(File theme, String id) {
        if (!SchemaKeyboardConfig.validId(id)) return false;
        if (new File(theme, "keyboards/" + id + ".lua").isFile()) return true;
        try (java.io.InputStream input = LuaApplication.getInstance().getAssets().open("themes/default/keyboards/" + id + ".lua")) {
            return input != null;
        } catch (Exception ignored) { return false; }
    }
    public static Result resolve(File theme, String schema, KeyboardState state,
                                 String preferred, LuaValue matcher, String alphabet) {
        String assigned = null;
        try { assigned = SchemaKeyboardConfig.resolve(theme, schema, state); }
        catch (IOException ignored) { /* A malformed mapping must not hide a working keyboard. */ }
        if (assigned != null && !assigned.isEmpty()) return new Result(assigned, false);
        if (assigned == null && preferred != null && !preferred.isEmpty() && KeyboardCatalog.isLockable(theme, preferred))
            return new Result(preferred, false);
        // An explicit empty mapping means get_keyboard, even if a same-named layout exists.
        if (assigned == null && exists(theme, schema)) return new Result(schema, true);
        if (matcher != null && matcher.isfunction()) {
            try {
                LuaValue value = matcher.call(LuaValue.valueOf(schema == null ? "" : schema),
                        LuaValue.valueOf(alphabet == null ? "" : alphabet));
                if (value.type() == LuaValue.TSTRING && exists(theme, value.tojstring())) return new Result(value.tojstring(), true);
            } catch (RuntimeException ignored) { /* Continue to local/bundled fallback. */ }
        }
        if (exists(theme, schema)) return new Result(schema, true);
        if (exists(theme, "qwerty36")) return new Result("qwerty36", true);
        if (exists(theme, "qwerty26")) return new Result("qwerty26", true);
        return new Result("qwerty36", true); // InputView can load the bundled emergency layout.
    }
    public static String alphabet(String schema, File user, File shared, boolean engineReady) {
        if (!SchemaKeyboardConfig.validId(schema)) return "";
        if (engineReady) try (RimeConfig config = RimeConfig.openSchema(schema)) {
            String alphabet = config.getString("speller/alphabet");
            if (alphabet != null && !alphabet.isEmpty()) return alphabet;
        } catch (RuntimeException ignored) {}
        return SchemaDocument.readAlphabet(user, shared, schema);
    }
}
