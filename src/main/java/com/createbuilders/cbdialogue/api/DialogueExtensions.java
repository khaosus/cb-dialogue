package com.createbuilders.cbdialogue.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * How other mods plug into dialogue trees. Register during mod construction or common setup; everything
 * here is read on the server thread.
 *
 * <ul>
 *   <li>{@link Condition}: a key in an "if" object, e.g. {@code {"quest_done": "intro"}}</li>
 *   <li>{@link Action}: a key in an "actions" list, e.g. {@code [{"start": "intro"}]}</li>
 *   <li>{@link Currency}: what an option's "cost" takes</li>
 *   <li>{@link Topics}: who knows which topic ("Ask about ...")</li>
 *   <li>{@link OptionSource}: extra answers a mod adds to a node at runtime</li>
 *   <li>{@link Decorator}: changes how an answer looks (kind, badge) at runtime</li>
 * </ul>
 * Registering a key that already exists replaces it: a mod can swap a built-in for its own version.
 */
public final class DialogueExtensions {
    private DialogueExtensions() {}

    /** Is the condition met? {@code value} is the JSON value under the key. */
    public interface Condition {
        boolean test(DialogueContext ctx, JsonElement value);

        /** Problems with the value, for /cbdialogue check ("where" prefixes each message). */
        default List<String> validate(JsonElement value, String where) {
            return List.of();
        }
    }

    public interface Action {
        void run(DialogueContext ctx, JsonElement value);

        default List<String> validate(JsonElement value, String where) {
            return List.of();
        }

        /** Free inventory slots this action needs; the answer is refused (with a message) until there are enough. */
        default int slotsNeeded(JsonElement value) {
            return 0;
        }
    }

    public interface Currency {
        /** Takes {@code amount} if the player has it; false (and takes nothing) if not. */
        boolean take(ServerPlayer player, int amount);

        long balance(ServerPlayer player);

        /** "20 Spurs", "3 levels". */
        Component format(int amount);
    }

    /** Which topics a player knows, and what they are called. Replace it to keep topics in your own data. */
    public interface Topics {
        boolean knows(ServerPlayer player, String topic);

        void learn(ServerPlayer player, String topic);

        /** Shown in the topic list; null = the tree's label, or the id made readable. */
        @Nullable
        default Component name(String topic) {
            return null;
        }
    }

    /** An answer a mod adds while the node is shown (e.g. "I lost the key"). */
    public record ExtraOption(Component label, DialogueView.Choice.Kind kind, @Nullable String next,
                              @Nullable java.util.function.Consumer<DialogueContext> onChoose) {}

    public interface OptionSource {
        /** @param listsTopics whether this node lists topics (the root does, by default) */
        List<ExtraOption> options(DialogueContext ctx, boolean listsTopics);
    }

    /** What a decorator may change about an answer from a tree. */
    public static final class Look {
        public DialogueView.Choice.Kind kind;
        @Nullable public Component badge;

        public Look(DialogueView.Choice.Kind kind, @Nullable Component badge) {
            this.kind = kind;
            this.badge = badge;
        }
    }

    public interface Decorator {
        /**
         * @param option the answer's JSON in the tree (for a topic: {"topic": id} plus the topic's own fields)
         * @param look   change kind or badge here
         */
        void decorate(DialogueContext ctx, JsonObject option, Look look);
    }

    /** Text in a tree may say %name% or %name:argument%; the placeholder registered as "name" fills it in. */
    public interface Placeholder {
        /** @param arg the text after the colon, or null for plain %name%; return null to leave the text as written */
        @Nullable
        String fill(DialogueContext ctx, @Nullable String arg);
    }

    // ------------------------------------------------------------------ registry

    private static final Map<String, Placeholder> PLACEHOLDERS = new LinkedHashMap<>();

    private static final Map<String, Condition> CONDITIONS = new LinkedHashMap<>();
    private static final Map<String, Action> ACTIONS = new LinkedHashMap<>();
    private static final Map<String, Currency> CURRENCIES = new LinkedHashMap<>();
    private static final List<OptionSource> SOURCES = new ArrayList<>();
    private static final List<Decorator> DECORATORS = new ArrayList<>();
    private static Topics topics;
    private static String defaultCurrency = "xp_levels";

    public static synchronized void condition(String key, Condition c) {
        CONDITIONS.put(key, c);
    }

    public static synchronized void action(String key, Action a) {
        ACTIONS.put(key, a);
    }

    public static synchronized void currency(String id, Currency c) {
        CURRENCIES.put(id, c);
    }

    /** The currency a plain number means in "cost": 20 (built-in default: "xp_levels"). */
    public static synchronized void defaultCurrency(String id) {
        defaultCurrency = id;
    }

    public static synchronized void optionSource(OptionSource s) {
        SOURCES.add(s);
    }

    public static synchronized void decorator(Decorator d) {
        DECORATORS.add(d);
    }

    /** A text placeholder: "name" fills %name% and %name:argument% in lines, labels, hints, messages and commands. */
    public static synchronized void placeholder(String name, Placeholder p) {
        PLACEHOLDERS.put(name, p);
    }

    @Nullable
    public static Placeholder placeholder(String name) {
        return PLACEHOLDERS.get(name);
    }

    public static synchronized void topics(Topics t) {
        topics = t;
    }

    @Nullable
    public static Condition condition(String key) {
        return CONDITIONS.get(key);
    }

    @Nullable
    public static Action action(String key) {
        return ACTIONS.get(key);
    }

    @Nullable
    public static Currency currency(String id) {
        return CURRENCIES.get(id);
    }

    public static String defaultCurrency() {
        return defaultCurrency;
    }

    public static java.util.Set<String> conditionKeys() {
        return Collections.unmodifiableSet(CONDITIONS.keySet());
    }

    public static java.util.Set<String> actionKeys() {
        return Collections.unmodifiableSet(ACTIONS.keySet());
    }

    public static List<OptionSource> optionSources() {
        return Collections.unmodifiableList(SOURCES);
    }

    public static List<Decorator> decorators() {
        return Collections.unmodifiableList(DECORATORS);
    }

    public static Topics topics() {
        return topics;
    }
}
