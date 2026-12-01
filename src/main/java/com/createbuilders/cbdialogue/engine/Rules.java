package com.createbuilders.cbdialogue.engine;

import com.createbuilders.cbdialogue.api.DialogueContext;
import com.createbuilders.cbdialogue.api.DialogueExtensions;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Conditions ("if": every key must hold; "not": {...}; "any": [{...}, ...]; "all": [{...}, ...]) and
 * actions (a list of one-key objects, run in order), looked up in {@link DialogueExtensions}.
 */
public final class Rules {
    private static final Logger LOG = LogUtils.getLogger();

    private Rules() {}

    public static boolean test(DialogueContext ctx, @Nullable JsonObject c) {
        if (c == null || c.isEmpty()) return true;
        for (String k : c.keySet()) {
            JsonElement v = c.get(k);
            switch (k) {
                case "not" -> {
                    if (test(ctx, v.getAsJsonObject())) return false;
                }
                case "any" -> {
                    boolean ok = false;
                    for (JsonElement e : v.getAsJsonArray()) if (test(ctx, e.getAsJsonObject())) { ok = true; break; }
                    if (!ok) return false;
                }
                case "all" -> {
                    for (JsonElement e : v.getAsJsonArray()) if (!test(ctx, e.getAsJsonObject())) return false;
                }
                default -> {
                    DialogueExtensions.Condition cond = DialogueExtensions.condition(k);
                    if (cond == null) return false;   // reported by check; unknown = never true
                    try {
                        if (!cond.test(ctx, v)) return false;
                    } catch (RuntimeException e) {
                        LOG.warn("[cbdialogue] condition '{}' failed in {}", k, ctx.where(), e);
                        return false;
                    }
                }
            }
        }
        return true;
    }

    public static List<String> validateCondition(JsonObject c, String where) {
        List<String> out = new ArrayList<>();
        for (String k : c.keySet()) {
            JsonElement v = c.get(k);
            switch (k) {
                case "not" -> {
                    if (v.isJsonObject()) out.addAll(validateCondition(v.getAsJsonObject(), where + ".not"));
                    else out.add(where + ": \"not\" takes an object");
                }
                case "any", "all" -> {
                    if (!v.isJsonArray()) out.add(where + ": \"" + k + "\" takes a list of objects");
                    else for (JsonElement e : v.getAsJsonArray()) {
                        if (e.isJsonObject()) out.addAll(validateCondition(e.getAsJsonObject(), where + "." + k));
                        else out.add(where + ": \"" + k + "\" takes a list of objects");
                    }
                }
                default -> {
                    DialogueExtensions.Condition cond = DialogueExtensions.condition(k);
                    if (cond == null) out.add(where + ": unknown condition \"" + k + "\" (known: " + DialogueExtensions.conditionKeys() + ", not, any, all)");
                    else out.addAll(cond.validate(v, where));
                }
            }
        }
        return out;
    }

    public static void run(DialogueContext ctx, @Nullable JsonArray actions) {
        if (actions == null) return;
        for (JsonElement e : actions) {
            if (!e.isJsonObject()) continue;
            for (String k : e.getAsJsonObject().keySet()) {
                DialogueExtensions.Action a = DialogueExtensions.action(k);
                if (a == null) {
                    LOG.warn("[cbdialogue] unknown action '{}' in {}", k, ctx.where());
                    continue;
                }
                try {
                    a.run(ctx, e.getAsJsonObject().get(k));
                } catch (RuntimeException ex) {
                    LOG.error("[cbdialogue] action '{}' failed in {}", k, ctx.where(), ex);
                }
            }
        }
    }

    public static List<String> validateActions(JsonArray actions, String where) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : actions) {
            if (!e.isJsonObject() || e.getAsJsonObject().size() != 1) {
                out.add(where + ": each action is an object with one key, e.g. {\"command\": \"say hi\"}");
                continue;
            }
            String k = e.getAsJsonObject().keySet().iterator().next();
            DialogueExtensions.Action a = DialogueExtensions.action(k);
            if (a == null) out.add(where + ": unknown action \"" + k + "\" (known: " + DialogueExtensions.actionKeys() + ")");
            else out.addAll(a.validate(e.getAsJsonObject().get(k), where));
        }
        return out;
    }

    public static int slotsNeeded(@Nullable JsonArray actions) {
        if (actions == null) return 0;
        int n = 0;
        for (JsonElement e : actions) {
            if (!e.isJsonObject()) continue;
            for (String k : e.getAsJsonObject().keySet()) {
                DialogueExtensions.Action a = DialogueExtensions.action(k);
                if (a != null) n += a.slotsNeeded(e.getAsJsonObject().get(k));
            }
        }
        return n;
    }

    /** Strings or a list of strings, as a list. */
    public static List<String> strings(JsonElement v) {
        List<String> out = new ArrayList<>();
        if (v.isJsonArray()) for (JsonElement e : v.getAsJsonArray()) out.add(e.getAsString());
        else out.add(v.getAsString());
        return out;
    }
}
