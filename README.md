# CB Dialogue

NPC conversations in a dialogue box instead of chat, for NeoForge 1.21.1.

Long speeches come in pages instead of filling the screen. Many answers scroll. "Ask about" topics fold into their own list. Everything said is in a history you can scroll back through. The game keeps running, and chat stays usable: press T to talk to people mid-conversation and the dialogue comes back when you're done.

Servers decide what is said. Write dialogue trees in a datapack (conditions, actions, topics, prices, cooldowns), and bind them to any entity. Mod developers can also call it from their own mods through a small API. **Players without the mod get the same conversation as clickable chat**, so the mod is safe to add to any server, and safe for players to have on servers that don't use it.

![A greeting with the speaker's portrait](docs/screenshots/01-greeting-portrait.png)

| | |
|---|---|
| ![Long speeches come in pages](docs/screenshots/02-long-speech-pages.png) | ![Narration](docs/screenshots/03-narration.png) |
| ![Many answers](docs/screenshots/05-many-answers.png) | ![Topics in their own list](docs/screenshots/06-ask-about-topics.png) |
| ![Prices and cooldowns](docs/screenshots/07-price-and-cooldown.png) | ![The conversation so far](docs/screenshots/04-history.png) |

## For players

| Key | What it does |
|---|---|
| Click, Space, Enter | Next page (the first press finishes the text if it is still appearing) |
| Tab | Skip to the answers |
| 1-9 | Pick an answer (during the text: skip to the answers) |
| Up/Down, Enter | Choose an answer with the keyboard |
| Backspace | Back out of the "Ask about" list |
| H, or scroll up over the text | The conversation so far |
| T or / | Chat. The conversation comes back when chat closes |
| Esc | Leave the conversation |

- **Answers:** quest answers are gold and listed first. Ways out of the conversation are listed last. An answer you can't pick yet is greyed out, and hovering it says why. A price or a cooldown shows at the right edge.
- **Grace period:** for the first moment after the answers appear, clicks are ignored, so a quick double-click on the text can't pick an answer you haven't read.
- **Walking away:** walking away from the speaker ends the conversation.

**Settings:** Mods > CB Dialogue > Config, or `config/cbdialogue-client.toml`:

| Setting | Default | |
|---|---|---|
| Text speed | FAST | INSTANT, FAST, NORMAL or SLOW |
| Box position | AUTO | AUTO keeps the box at the bottom and moves it right of the chat when there is room. Also BOTTOM or TOP |
| Box width | 400 | Narrower lines are easier to read |
| Speaker portrait | on | |
| Group topics | on | 4 or more topics get their own list |
| Sounds | on | Quiet clicks |
| Key hints | on | The hint line along the bottom |
| Animations | on | The slide-in, the blinking "more" marker |

The narrator reads each line and the list of answers when it is turned on.

## For servers

Put the jar in the server's `mods` folder. Players install it like any other mod (or get it in your modpack). Nothing breaks for players without it: they get clickable chat.

### Dialogue trees (datapacks)

A tree is a JSON file at `data/<namespace>/cbdialogue/<name>.json`, with id `<namespace>:<name>`. It reloads with `/reload`.

Open a tree with a command, or bind it to any entity so right-clicking that entity opens it:

```
/cbdialogue open @p mypack:archivist [speaker entity]
/cbdialogue bind <entity> mypack:archivist      (unbind <entity> to undo)
```

Add `"@grab": 3` to the tree and a bound entity also starts the conversation when a player walks within 3 blocks.

There is a complete example in [`examples/cbdialogue-example`](examples/cbdialogue-example). Copy the folder into `world/datapacks`, then run `/reload` and `/cbdialogue open @s cbdialogue_example:archivist`.

```json
{
  "@speaker": {"name": "Archivist Quill", "color": "#7FB8E6"},
  "@max_distance": 8,
  "@topics": {
    "tide_clocks": {"node": "about_tide_clocks", "label": "The tide clocks"},
    "bells": "about_bells"
  },
  "root": {
    "redirect": [{"if": {"flag": {"angry": "yes"}}, "to": "go_away"}],
    "lines": [
      {"first_of": [
        {"text": "Back again, %player%?", "if": {"visited": "root"}},
        "Ah, a visitor."
      ]},
      {"text": "She looks up over her spectacles.", "style": "narration"},
      "Ask me about anything on these shelves."
    ],
    "options": [
      {"label": "I brought the ledger.", "kind": "quest", "if": {"has": {"item": "minecraft:book", "count": 1}},
       "actions": [{"take": "minecraft:book"}, {"flag": {"ledger": "given"}}], "next": "thanks"},
      {"label": "Sell me a map.", "cost": {"xp_levels": 3}, "actions": [{"give": "minecraft:map"}], "next": "map"},
      {"label": "Mend this page?", "cooldown": {"key": "mend", "seconds": 120}, "next": "mended"},
      {"label": "Goodbye."}
    ]
  },
  "thanks": {"lines": ["Splendid."], "options": [{"label": "Back", "next": "root"}]}
}
```

**Tree settings** (keys starting with `@`):

| Key | |
|---|---|
| `@speaker` | Who talks when there is no speaker entity: `"Name"` or `{"name", "color": "#RRGGBB"}`. With a speaker entity, its name is used unless this is set |
| `@topics` | Topic id -> the node that answers it (`"node"` or `{"node", "label"}`). A topic shows as an answer once the player knows it (action `topic`) |
| `@max_distance` | Blocks the player may walk from the speaker before the conversation ends (default 8, 0 = never) |
| `@grab` | Entities bound to this tree start the conversation when a player walks this close, as if clicked: `3` or `{"range": 3, "once": true, "cooldown_seconds": 300, "if": {...}}`. `once` (default `true`): only if the player has never had this tree open. Otherwise once per approach, at most every `cooldown_seconds`. Never mid-conversation, through a wall or right after joining. Range up to 16 |
| `@legacy` | Lines are chat strings like `"§c[Name]§r text"`: the `[Name]` becomes the speaker, and a line starting with `§7` is narration |

**Nodes.** Every other key is a node. A conversation starts at `root`.

| Key | |
|---|---|
| `lines` | Shown in order. Each is a string, a JSON text component, `{"text", "if", "speaker", "style"}` (`"text"` may be a list), or `{"first_of": [...]}` (the first line whose condition holds). `style` is `speech` (default), `narration` or `note`; `speaker` is `"Name"` or `{"name", "color"}` |
| `options` | The answers (below) |
| `redirect` | `[{"if": {...}, "to": "node"}]`: the first match is shown instead of this node |
| `topics` | Whether this node lists the topics the player knows (default: only `root`) |

**Answers.**

| Key | |
|---|---|
| `label` | What the player says (string or text component) |
| `next` | Node to go to. Without it, the answer ends the conversation |
| `if` | Only shown when the condition holds (checked again when picked) |
| `actions` | Run in order when picked (below) |
| `kind` | `normal`, `quest` (gold, listed first), `topic`, `exit` (listed last). Default: `exit` for an answer with no `next`, no actions and no command, else `normal` |
| `cost` | `{"xp_levels": 3}`, `{"item": "minecraft:emerald", "count": 2}`, `{"currency": "id", "amount": 20}`, or a number in the default currency. Taken when picked. Refused with a message if the player can't pay |
| `cooldown` | `{"key": "heal", "seconds": 600}`: per player, shared by every answer with the same key, kept across restarts |
| `hint` | Tooltip text |
| `close` | `true`: end the conversation even if `next` is set |
| `command` | A command run as the player, with the player's permissions |

Text can use `%player%` (the player's name), `%npc%` (the speaker entity's name) and any placeholder a mod registers (`%name%` or `%name:argument%`). Strings may use `§` colour codes.

**Conditions** (`"if": {...}`): every key must hold.

| Key | Holds when |
|---|---|
| `tag` | The player has these tag(s) |
| `advancement` | The player has these advancement(s) |
| `flag` | `{"key": "value"}`: dialogue flags set by the `flag` action |
| `topic` / `no_topic` | The player knows / doesn't know these topic(s) |
| `visited` | The player has seen these node(s) before (`"node"` in this tree, or `"ns:tree/node"`) |
| `score` | `{"objective": 5}` (at least 5) or `{"objective": {"min": 1, "max": 9}}` |
| `has` | Carries an item: `"minecraft:emerald"` or `{"item", "count"}` |
| `xp_levels` | At least this many levels |
| `free_slots` | At least this many empty inventory slots |
| `permission` | Permission level at least this |
| `dimension` | In one of these dimension(s) |
| `not` / `any` / `all` | `{...}` / `[{...}, ...]` / `[{...}, ...]` |

**Actions** (`"actions": [{...}, ...]`): one key per object.

| Key | Does |
|---|---|
| `command` | Runs a command as the server, at the player (`%player%` filled in). Admin-written trees only |
| `player_command` | Runs a command as the player |
| `message` | A chat message to the player |
| `flag` | `{"key": "value"}` (`null` clears) |
| `topic` / `forget_topic` | Learn / forget topic(s) |
| `tag` / `untag` | Add / remove player tag(s) |
| `score` | `{"objective": 2}` adds, `{"objective": {"set": 5}}` sets |
| `give` / `take` | `"minecraft:bread"` or `{"item", "count"}`. An answer that gives items is refused until there is room |
| `xp_levels` | Adds levels (negative takes them) |
| `sound` | Plays a sound to the player |

**Checking trees.** `/cbdialogue check` lists every problem: missing nodes, unknown conditions or actions, bad values. `/cbdialogue list` shows the loaded trees.

### Java API

Depend on the jar and call `CBDialogueAPI` on the server thread.

Show a conversation you build yourself:

```java
DialogueView view = DialogueView.builder(Speaker.of(Component.literal("Hedda"), 0xFF5A3C, npcEntity))
        .say(Component.literal("Ring the bell once. Once, mind you."))
        .narrate(Component.literal("Behind her, every shelf is labelled."))
        .choice(Choice.of(Component.literal("I need a gasket.")).withKind(Choice.Kind.QUEST))
        .choice(Choice.of(Component.literal("Goodbye.")).withKind(Choice.Kind.EXIT))
        .build();
CBDialogueAPI.show(player, view, (p, index) -> {
    if (index == 0) { /* show the next view, or return true to keep this one open */ }
    return false;   // false: this answer ends the conversation (unless you showed a new view)
});
```

Run trees, including trees you register from your own config:

```java
CBDialogueAPI.registerTree(ResourceLocation.fromNamespaceAndPath("mymod", "guide"), json);
CBDialogueAPI.openTree(player, id, npcEntity, null);
```

Plug your own systems into trees with `DialogueExtensions`:

- `condition(key, ...)` and `action(key, ...)`: new keys for `if` and `actions` (registering an existing key replaces it).
- `currency(id, ...)` and `defaultCurrency(id)`: what `cost` takes.
- `topics(...)`: keep topic knowledge in your own player data.
- `optionSource(...)`: add answers at runtime.
- `decorator(...)`: change an answer's kind or badge at runtime.
- `placeholder(name, ...)`: fill `%name%` or `%name:argument%` in lines, labels, hints, messages and commands.

`DialogueEvent.Open` (cancellable), `NodeEnter` and `End` are posted on the NeoForge event bus.

Notes:

- `CBDialogueAPI.choose(player, i)` and `shownAnswers(player)` let bots, tests and scripted scenes drive a conversation.
- A speaker entity that only exists on clients (a fake player body, say) can be the portrait, while a real entity is used for the walk-away distance: see `CBDialogueAPI.show(player, view, handler, anchor)`.

## Compatibility

- Minecraft 1.21.1, NeoForge 21.1 (built against 21.1.249; tested on 21.1.249 and 21.1.268).
- The mod is optional on both sides: a server can run it without players having it, and players can have it on servers without it.
- The network protocol is versioned (`cbdialogue:show_v1` and so on). A client and server with different protocol versions fall back to chat.

## Building

```
./gradlew build      -> build/libs/cbdialogue-<version>.jar
```

## License

MIT. See [LICENSE](LICENSE). Made for the CreateBuilders server.
