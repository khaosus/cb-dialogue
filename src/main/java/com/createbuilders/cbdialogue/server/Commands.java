package com.createbuilders.cbdialogue.server;

import com.createbuilders.cbdialogue.CBDialogue;
import com.createbuilders.cbdialogue.engine.Engine;
import com.createbuilders.cbdialogue.engine.Trees;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Map;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * /cbdialogue choose &lt;session&gt; &lt;answer&gt;   (anyone: what the chat answers run)
 * /cbdialogue open &lt;players&gt; &lt;tree&gt; [speaker]
 * /cbdialogue bind &lt;entity&gt; &lt;tree&gt;  |  unbind &lt;entity&gt;
 * /cbdialogue close &lt;players&gt;
 * /cbdialogue check  |  list
 */
public final class Commands {
    private Commands() {}

    public static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext ctx) {
        d.register(literal("cbdialogue")
                .then(literal("choose")
                        .then(argument("session", IntegerArgumentType.integer(0))
                                .then(argument("answer", IntegerArgumentType.integer(0))
                                        .executes(c -> {
                                            ServerPlayer p = c.getSource().getPlayerOrException();
                                            Sessions.choose(p, IntegerArgumentType.getInteger(c, "session"), IntegerArgumentType.getInteger(c, "answer"));
                                            return 1;
                                        }))))
                .then(literal("open").requires(s -> s.hasPermission(2))
                        .then(argument("players", EntityArgument.players())
                                .then(argument("tree", ResourceLocationArgument.id()).suggests((c, b) -> SharedSuggestionProvider.suggestResource(Trees.all().keySet(), b))
                                        .executes(c -> open(c, null))
                                        .then(argument("speaker", EntityArgument.entity())
                                                .executes(c -> open(c, EntityArgument.getEntity(c, "speaker")))))))
                .then(literal("bind").requires(s -> s.hasPermission(2))
                        .then(argument("entity", EntityArgument.entity())
                                .then(argument("tree", ResourceLocationArgument.id()).suggests((c, b) -> SharedSuggestionProvider.suggestResource(Trees.all().keySet(), b))
                                        .executes(c -> {
                                            Entity e = EntityArgument.getEntity(c, "entity");
                                            ResourceLocation id = ResourceLocationArgument.getId(c, "tree");
                                            e.getPersistentData().putString(CBDialogue.BIND_KEY, id.toString());
                                            Grabs.track(e);
                                            var t = Trees.get(id);
                                            ok(c, "Right-clicking " + e.getName().getString() + " now opens " + id
                                                    + (t == null ? " (no such tree loaded yet)" : t.grab() != null ? " (and it grabs players within " + t.grab().range() + " blocks)" : "") + ".");
                                            return 1;
                                        }))))
                .then(literal("unbind").requires(s -> s.hasPermission(2))
                        .then(argument("entity", EntityArgument.entity())
                                .executes(c -> {
                                    Entity e = EntityArgument.getEntity(c, "entity");
                                    e.getPersistentData().remove(CBDialogue.BIND_KEY);
                                    Grabs.untrack(e);
                                    ok(c, e.getName().getString() + " no longer opens a dialogue.");
                                    return 1;
                                })))
                .then(literal("close").requires(s -> s.hasPermission(2))
                        .then(argument("players", EntityArgument.players())
                                .executes(c -> {
                                    int n = 0;
                                    for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) {
                                        Engine.close(p);
                                        n++;
                                    }
                                    int done = n;
                                    ok(c, "Closed " + done + " conversation(s).");
                                    return n;
                                })))
                .then(literal("check").requires(s -> s.hasPermission(2)).executes(Commands::check))
                .then(literal("list").requires(s -> s.hasPermission(2)).executes(c -> {
                    var all = Trees.all();
                    ok(c, all.size() + " dialogue tree(s): " + String.join(", ", all.keySet().stream().map(ResourceLocation::toString).toList()));
                    return all.size();
                })));
    }

    private static int open(CommandContext<CommandSourceStack> c, Entity speaker) throws CommandSyntaxException {
        ResourceLocation id = ResourceLocationArgument.getId(c, "tree");
        if (Trees.get(id) == null) {
            c.getSource().sendFailure(Component.literal("No dialogue tree " + id + " (see /cbdialogue list)."));
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) if (Engine.open(p, id, speaker, null)) n++;
        return n;
    }

    private static int check(CommandContext<CommandSourceStack> c) {
        Map<ResourceLocation, List<String>> probs = Trees.problems();
        if (probs.isEmpty()) {
            ok(c, "All " + Trees.all().size() + " dialogue tree(s) are fine.");
            return 1;
        }
        int n = 0;
        for (var e : probs.entrySet()) {
            for (String s : e.getValue()) {
                c.getSource().sendSystemMessage(Component.literal(s).withStyle(ChatFormatting.RED));
                if (++n >= 50) {
                    c.getSource().sendSystemMessage(Component.literal("... and more (see the server log).").withStyle(ChatFormatting.GRAY));
                    return 0;
                }
            }
        }
        return 0;
    }

    private static void ok(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
    }
}
