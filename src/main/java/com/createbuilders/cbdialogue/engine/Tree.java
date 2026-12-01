package com.createbuilders.cbdialogue.engine;

import com.createbuilders.cbdialogue.api.DialogueExtensions;
import com.createbuilders.cbdialogue.api.DialogueView.Beat;
import com.createbuilders.cbdialogue.api.DialogueView.Choice;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A parsed dialogue tree. The JSON format (docs: README "Dialogue trees"):
 * <pre>
 * {
 *   "@speaker": {"name": "Hedda", "color": "#FF5A3C"},   who talks when no speaker entity is given
 *   "@topics": {"engines": "about_engines", "bell": {"node": "about_bell", "label": "The bell"}},
 *   "@legacy": true,        lines are "§c[Name]§r text" chat strings: the [Name] becomes the speaker,
 *                           and a line starting with §7 is narration
 *   "@max_distance": 8,     walk further than this from the speaker and the conversation ends
 *   "@grab": {"range": 3},  entities bound to this tree start the conversation when a player walks this close
 *                           ("once": true (default) = only if the player has never had this tree open;
 *                           "cooldown_seconds": 300 when once is false; "if": {...} = only when this holds)
 *   "root": {
 *     "redirect": [{"if": {...}, "to": "other"}],
 *     "lines": ["text", {"text": "...", "if": {...}, "speaker": "Gasket", "style": "narration"},
 *               {"first_of": [{"text": "...", "if": {...}}, "fallback"]}],
 *     "options": [{"label": "...", "next": "node", "if": {...}, "actions": [{...}], "command": "...",
 *                  "kind": "quest|topic|exit|normal", "close": true, "hint": "...",
 *                  "cost": 20 | {"currency": "id", "amount": 20} | {"item": "id", "count": 2} | {"xp_levels": 3},
 *                  "cooldown": {"key": "heal", "seconds": 600}}],
 *     "topics": true
 *   }
 * }
 * </pre>
 * Text is a string (with § codes and %player%/%npc%) or a JSON text component.
 */
public record Tree(ResourceLocation id, @Nullable String speakerName, int speakerColor, boolean legacy, double maxDistance,
                   @Nullable Grab grab, Map<String, Node> nodes, Map<String, Topic> topics, List<String> problems, JsonObject raw) {

    /** "@grab": a bound entity pulls a player who comes within range into the conversation (Grabs). */
    public record Grab(double range, boolean once, long cooldownMs, @Nullable JsonObject cond) {}

    public record Node(List<Line> lines, List<OptionDef> options, List<Redirect> redirects, @Nullable Boolean topics) {}

    /** A line: one or more texts shown together, or a first_of ladder (the first alternative that applies). */
    public record Line(List<Text> texts, @Nullable JsonObject cond, @Nullable List<Line> firstOf) {}

    /** speaker: null = the conversation's speaker. kind null = decide from the text (legacy mode). */
    public record Text(JsonElement value, @Nullable String speaker, int speakerColor, @Nullable Beat.Kind kind) {}

    public record OptionDef(JsonElement label, @Nullable String next, @Nullable String command, @Nullable JsonObject cond,
                            @Nullable JsonArray actions, @Nullable Choice.Kind kind, boolean close, @Nullable Cost cost,
                            @Nullable String cooldownKey, int cooldownSeconds, @Nullable JsonElement hint, JsonObject raw) {
        /** Ends the conversation and does nothing else: listed last as an exit. */
        boolean plainExit() {
            return next == null && command == null && (actions == null || actions.isEmpty());
        }
    }

    public record Cost(String currency, int amount, @Nullable String item) {}

    public record Redirect(@Nullable JsonObject cond, String to) {}

    public record Topic(String id, String node, @Nullable JsonElement label, JsonObject raw) {}

    private static final Set<String> OPTION_KEYS = Set.of("label", "next", "if", "requires", "actions", "command", "kind",
            "close", "cost", "cooldown", "hint");

    public static Tree parse(ResourceLocation id, JsonObject root) {
        List<String> probs = new ArrayList<>();
        String sName = null;
        int sColor = -1;
        if (root.has("@speaker")) {
            JsonElement s = root.get("@speaker");
            if (s.isJsonPrimitive()) sName = s.getAsString();
            else {
                JsonObject so = s.getAsJsonObject();
                sName = so.has("name") ? so.get("name").getAsString() : null;
                sColor = so.has("color") ? color(so.get("color").getAsString(), probs, id + " @speaker") : -1;
            }
        }
        boolean legacy = root.has("@legacy") && root.get("@legacy").getAsBoolean();
        double maxDist = root.has("@max_distance") ? root.get("@max_distance").getAsDouble() : 8;
        Grab grab = null;
        if (root.has("@grab")) {
            JsonElement g = root.get("@grab");
            if (g.isJsonPrimitive()) grab = new Grab(g.getAsDouble(), true, 300_000, null);
            else if (g.isJsonObject()) {
                JsonObject go = g.getAsJsonObject();
                grab = new Grab(go.has("range") ? go.get("range").getAsDouble() : 3,
                        !go.has("once") || go.get("once").getAsBoolean(),
                        (long) (1000 * (go.has("cooldown_seconds") ? go.get("cooldown_seconds").getAsDouble() : 300)),
                        go.has("if") && go.get("if").isJsonObject() ? go.getAsJsonObject("if") : null);
            } else probs.add(id + " @grab: a range in blocks or {\"range\", \"once\", \"cooldown_seconds\", \"if\"}");
            if (grab != null && (grab.range() <= 0 || grab.range() > 16)) {
                probs.add(id + " @grab: range must be above 0 and at most 16");
                grab = null;
            }
        }

        Map<String, Topic> topics = new LinkedHashMap<>();
        if (root.has("@topics")) {
            JsonObject t = root.getAsJsonObject("@topics");
            for (String k : t.keySet()) {
                JsonElement v = t.get(k);
                if (v.isJsonObject()) {
                    JsonObject o = v.getAsJsonObject();
                    if (!o.has("node")) {
                        probs.add(id + ": topic '" + k + "' needs \"node\"");
                        continue;
                    }
                    topics.put(k, new Topic(k, o.get("node").getAsString(), o.get("label"), o));
                } else {
                    topics.put(k, new Topic(k, v.getAsString(), null, new JsonObject()));
                }
            }
        }

        Map<String, Node> nodes = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            if (e.getKey().startsWith("@")) continue;
            String where = id + "/" + e.getKey();
            if (!e.getValue().isJsonObject()) {
                probs.add(where + ": a node must be an object");
                continue;
            }
            JsonObject n = e.getValue().getAsJsonObject();
            List<Line> lines = new ArrayList<>();
            if (n.has("lines")) for (JsonElement le : n.getAsJsonArray("lines")) lines.add(line(le, probs, where));
            List<OptionDef> options = new ArrayList<>();
            if (n.has("options")) for (JsonElement oe : n.getAsJsonArray("options")) {
                OptionDef o = option(oe, probs, where);
                if (o != null) options.add(o);
            }
            List<Redirect> redirects = new ArrayList<>();
            if (n.has("redirect")) for (JsonElement re : n.getAsJsonArray("redirect")) {
                JsonObject r = re.getAsJsonObject();
                if (!r.has("to")) {
                    probs.add(where + ": a redirect needs \"to\"");
                    continue;
                }
                redirects.add(new Redirect(cond(r, probs, where + " redirect"), r.get("to").getAsString()));
            }
            nodes.put(e.getKey(), new Node(lines, options, redirects, n.has("topics") ? n.get("topics").getAsBoolean() : null));
        }

        // Links that go nowhere are the usual mistake.
        for (var e : nodes.entrySet()) {
            for (OptionDef o : e.getValue().options())
                if (o.next() != null && !nodes.containsKey(o.next())) probs.add(id + "/" + e.getKey() + ": answer " + o.label() + " goes to missing node '" + o.next() + "'");
            for (Redirect r : e.getValue().redirects())
                if (!nodes.containsKey(r.to())) probs.add(id + "/" + e.getKey() + ": redirect to missing node '" + r.to() + "'");
        }
        for (Topic t : topics.values()) if (!nodes.containsKey(t.node())) probs.add(id + ": topic '" + t.id() + "' answers with missing node '" + t.node() + "'");
        if (!nodes.containsKey("root")) probs.add(id + ": no \"root\" node (where every conversation starts)");
        return new Tree(id, sName, sColor, legacy, maxDist, grab, Map.copyOf(nodes), topics, List.copyOf(probs), root);
    }

    private static Line line(JsonElement le, List<String> probs, String where) {
        if (!le.isJsonObject()) return new Line(List.of(new Text(le, null, -1, null)), null, null);
        JsonObject lo = le.getAsJsonObject();
        JsonObject c = cond(lo, probs, where);
        if (lo.has("first_of")) {
            List<Line> alts = new ArrayList<>();
            for (JsonElement a : lo.getAsJsonArray("first_of")) alts.add(line(a, probs, where));
            return new Line(List.of(), c, alts);
        }
        // A JSON text component (has "translate"/"text" but no dialogue keys) is a plain line.
        if (!lo.has("text") && !lo.has("if") && !lo.has("requires")) return new Line(List.of(new Text(lo, null, -1, null)), null, null);
        String speaker = null;
        int color = -1;
        if (lo.has("speaker")) {
            JsonElement s = lo.get("speaker");
            if (s.isJsonObject()) {
                speaker = s.getAsJsonObject().get("name").getAsString();
                if (s.getAsJsonObject().has("color")) color = color(s.getAsJsonObject().get("color").getAsString(), probs, where);
            } else speaker = s.getAsString();
        }
        Beat.Kind kind = null;
        if (lo.has("style")) {
            switch (lo.get("style").getAsString().toLowerCase(Locale.ROOT)) {
                case "speech" -> kind = Beat.Kind.SPEECH;
                case "narration" -> kind = Beat.Kind.NARRATION;
                case "note" -> kind = Beat.Kind.NOTE;
                default -> probs.add(where + ": style is speech, narration or note");
            }
        }
        List<Text> texts = new ArrayList<>();
        JsonElement t = lo.get("text");
        if (t == null) probs.add(where + ": a line object needs \"text\" or \"first_of\"");
        else if (t.isJsonArray()) for (JsonElement x : t.getAsJsonArray()) texts.add(new Text(x, speaker, color, kind));
        else texts.add(new Text(t, speaker, color, kind));
        return new Line(texts, c, null);
    }

    @Nullable
    private static OptionDef option(JsonElement oe, List<String> probs, String where) {
        if (!oe.isJsonObject() || !oe.getAsJsonObject().has("label")) {
            probs.add(where + ": every answer needs a \"label\"");
            return null;
        }
        JsonObject o = oe.getAsJsonObject();
        String w = where + " answer " + o.get("label");
        for (String k : o.keySet()) if (!OPTION_KEYS.contains(k)) probs.add(w + ": unknown field \"" + k + "\"");
        JsonArray actions = o.has("actions") ? o.getAsJsonArray("actions") : null;
        if (actions != null) probs.addAll(Rules.validateActions(actions, w));
        Choice.Kind kind = null;
        if (o.has("kind")) {
            try {
                kind = Choice.Kind.valueOf(o.get("kind").getAsString().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                probs.add(w + ": kind is normal, quest, topic or exit");
            }
        }
        Cost cost = null;
        if (o.has("cost")) {
            JsonElement c = o.get("cost");
            if (c.isJsonPrimitive()) cost = new Cost(DialogueExtensions.defaultCurrency(), c.getAsInt(), null);
            else {
                JsonObject co = c.getAsJsonObject();
                if (co.has("xp_levels")) cost = new Cost("xp_levels", co.get("xp_levels").getAsInt(), null);
                else if (co.has("item")) cost = new Cost("item", co.has("count") ? co.get("count").getAsInt() : 1, co.get("item").getAsString());
                else if (co.has("currency")) cost = new Cost(co.get("currency").getAsString(), co.has("amount") ? co.get("amount").getAsInt() : 1, null);
                else probs.add(w + ": cost is a number, {\"currency\", \"amount\"}, {\"item\", \"count\"} or {\"xp_levels\"}");
            }
            if (cost != null && cost.amount() < 0) probs.add(w + ": cost can't be negative");
        }
        String cdKey = null;
        int cdSec = 0;
        if (o.has("cooldown")) {
            JsonObject cd = o.getAsJsonObject("cooldown");
            if (!cd.has("key") || !cd.has("seconds")) probs.add(w + ": cooldown needs \"key\" and \"seconds\"");
            else {
                cdKey = cd.get("key").getAsString();
                cdSec = cd.get("seconds").getAsInt();
            }
        }
        return new OptionDef(o.get("label"), o.has("next") ? o.get("next").getAsString() : null,
                o.has("command") ? o.get("command").getAsString() : null, cond(o, probs, w), actions, kind,
                o.has("close") && o.get("close").getAsBoolean(), cost, cdKey, cdSec, o.get("hint"), o);
    }

    @Nullable
    private static JsonObject cond(JsonObject o, List<String> probs, String where) {
        JsonObject c = o.has("if") ? o.getAsJsonObject("if") : o.has("requires") ? o.getAsJsonObject("requires") : null;
        if (c != null) probs.addAll(Rules.validateCondition(c, where));
        return c;
    }

    static int color(String s, List<String> probs, String where) {
        try {
            return Integer.parseInt(s.startsWith("#") ? s.substring(1) : s, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            probs.add(where + ": colour must be \"#RRGGBB\"");
            return -1;
        }
    }
}
