# Changelog

## 1.0.6

- **Fix:** per-player dialogue data (flags, topics, cooldowns, visited nodes) now survives death. Before, it was reset when the player died or left the End. Existing data is moved over when it is next used.
- **Grab:** `"@grab"` on a tree makes entities bound to it start the conversation when a player walks within range, as if they had clicked. Once per player by default, or once per approach with a cooldown, with an optional condition. Bound entities are tracked as they load, so it costs nothing where unused.
- `/cbdialogue bind` says when the tree grabs.
- `"visited": "@opened"` holds once the player has had the tree open.

## 1.0.4 (first public release)

- **Dialogue box:**
  - Pages that break at sentence ends, with a page counter.
  - A name plate in the speaker's colour, and an optional live portrait of the speaker.
  - Narration and notes styled apart from speech.
  - Typewriter text at a speed the player chooses (instant, fast, normal or slow).
- **Answers:**
  - Quest answers first and exits last, with a price or cooldown badge.
  - Greyed-out answers show why on hover.
  - The list scrolls a whole row at a time.
  - 4 or more topics fold into an "Ask about..." list.
  - A short grace period after the answers appear stops a double-click from picking one unread.
- **History:** the conversation so far (H, or scroll up over the text).
- **Chat and the world:**
  - The game keeps running.
  - The box moves right of the chat when there is room.
  - T or / opens chat, and the conversation comes back afterwards.
- **Walking away:** walking away from the speaker ends the conversation. A conversation opened from further away ends if the player moves further away still.
- **Dialogue trees in datapacks:**
  - Lines, answers, redirects and topics.
  - Built-in conditions and actions, plus prices in levels, items or any registered currency.
  - Per-player cooldowns.
  - `/cbdialogue check` lists problems.
- **Java API:** `CBDialogueAPI` for views you build yourself, and `DialogueExtensions` for your own conditions, actions, currencies, topics, extra answers, answer decorations and text placeholders (`%name%`, `%name:argument%`). Events: Open, NodeEnter, End.
- **Chat fallback:** players without the mod get the same conversation as clickable chat.
- **Commands:** `/cbdialogue open`, `bind`, `unbind`, `close`, `check`, `list`.
