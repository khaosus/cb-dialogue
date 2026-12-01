package com.createbuilders.cbdialogue.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/** config/cbdialogue-client.toml; also editable in game (Mods > CB Dialogue > Config). */
public final class ClientConfig {
    public enum TextSpeed {
        INSTANT(0), FAST(90), NORMAL(55), SLOW(30);

        public final int charsPerSecond;

        TextSpeed(int cps) {
            this.charsPerSecond = cps;
        }
    }

    public enum Position { AUTO, BOTTOM, TOP }

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.EnumValue<TextSpeed> TEXT_SPEED;
    public static final ModConfigSpec.EnumValue<Position> POSITION;
    public static final ModConfigSpec.IntValue MAX_WIDTH;
    public static final ModConfigSpec.BooleanValue PORTRAIT;
    public static final ModConfigSpec.BooleanValue GROUP_TOPICS;
    public static final ModConfigSpec.BooleanValue SOUNDS;
    public static final ModConfigSpec.BooleanValue HINTS;
    public static final ModConfigSpec.BooleanValue ANIMATIONS;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        TEXT_SPEED = b.comment("How fast text appears. INSTANT shows each line at once.")
                .translation("cbdialogue.config.text_speed").defineEnum("textSpeed", TextSpeed.FAST);
        POSITION = b.comment("Where the dialogue box sits. AUTO: at the bottom, moved right of the chat when there is room, so chat stays readable.")
                .translation("cbdialogue.config.position").defineEnum("position", Position.AUTO);
        MAX_WIDTH = b.comment("Widest the dialogue box gets (GUI pixels). Narrower lines are easier to read.")
                .translation("cbdialogue.config.max_width").defineInRange("maxWidth", 400, 240, 640);
        PORTRAIT = b.comment("Show the speaker beside the text.")
                .translation("cbdialogue.config.portrait").define("portrait", true);
        GROUP_TOPICS = b.comment("Put 4 or more \"Ask about\" topics in their own list instead of one long list of answers.")
                .translation("cbdialogue.config.group_topics").define("groupTopics", true);
        SOUNDS = b.comment("Quiet clicks when text continues and when you answer.")
                .translation("cbdialogue.config.sounds").define("sounds", true);
        HINTS = b.comment("Show the key hints along the bottom of the box.")
                .translation("cbdialogue.config.hints").define("hints", true);
        ANIMATIONS = b.comment("Slide the box in when a conversation starts.")
                .translation("cbdialogue.config.animations").define("animations", true);
        SPEC = b.build();
    }

    private ClientConfig() {}
}
