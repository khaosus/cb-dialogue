package com.createbuilders.cbdialogue;

import com.createbuilders.cbdialogue.engine.BuiltIns;
import com.createbuilders.cbdialogue.engine.Engine;
import com.createbuilders.cbdialogue.engine.Trees;
import com.createbuilders.cbdialogue.net.Payloads;
import com.createbuilders.cbdialogue.server.Commands;
import com.createbuilders.cbdialogue.server.Sessions;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * CB Dialogue: NPC conversations in a screen instead of chat. Server mods (or datapack dialogue trees)
 * decide what is said and which answers there are; players with the mod see it in the dialogue screen,
 * players without it get clickable chat. Works on servers with or without players having it installed.
 */
@Mod(CBDialogue.MODID)
public final class CBDialogue {
    public static final String MODID = "cbdialogue";
    /** Entity persistent-data key for /cbdialogue bind: right-clicking the entity opens this tree. */
    public static final String BIND_KEY = "cbdialogue:tree";

    public CBDialogue(IEventBus modBus, ModContainer container) {
        BuiltIns.register();
        modBus.addListener(CBDialogue::registerPayloads);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onReloadListeners);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onCommands);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onTick);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onLogout);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onStopped);
        NeoForge.EVENT_BUS.addListener(CBDialogue::onInteract);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) -> com.createbuilders.cbdialogue.server.Grabs.track(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent e) -> com.createbuilders.cbdialogue.server.Grabs.untrack(e.getEntity()));
        if (FMLEnvironment.dist == Dist.CLIENT) com.createbuilders.cbdialogue.client.ClientInit.init(modBus, container);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1").optional();
        // Client handlers live in the client package; the lambdas only touch it when a packet arrives (never on a server).
        r.playToClient(Payloads.Show.TYPE, Payloads.Show.CODEC, (p, ctx) -> com.createbuilders.cbdialogue.client.ClientHandlers.show(p));
        r.playToClient(Payloads.Close.TYPE, Payloads.Close.CODEC, (p, ctx) -> com.createbuilders.cbdialogue.client.ClientHandlers.close(p));
        r.playToClient(Payloads.Notice.TYPE, Payloads.Notice.CODEC, (p, ctx) -> com.createbuilders.cbdialogue.client.ClientHandlers.notice(p));
        r.playToServer(Payloads.Choose.TYPE, Payloads.Choose.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) Sessions.choose(sp, p.session(), p.index());
        });
        r.playToServer(Payloads.Leave.TYPE, Payloads.Leave.CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) Sessions.leave(sp, p.session());
        });
    }

    private static void onReloadListeners(AddReloadListenerEvent event) {
        event.addListener(new Trees.Loader());
    }

    private static void onCommands(RegisterCommandsEvent event) {
        Commands.register(event.getDispatcher(), event.getBuildContext());
    }

    private static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 10 == 0) {
            Sessions.tick(event.getServer());
            com.createbuilders.cbdialogue.server.Grabs.tick();
        }
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Sessions.logout(p);
            Engine.logout(p);
        }
    }

    private static void onStopped(ServerStoppedEvent event) {
        Sessions.clear();
        Engine.clear();
        com.createbuilders.cbdialogue.server.Grabs.clear();
    }

    /** Right-click an entity bound with /cbdialogue bind. */
    private static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND || !(event.getEntity() instanceof ServerPlayer p)) return;
        String tree = event.getTarget().getPersistentData().getString(BIND_KEY);
        if (tree.isEmpty()) return;
        ResourceLocation id = ResourceLocation.tryParse(tree);
        if (id == null) return;
        if (Engine.open(p, id, event.getTarget(), null)) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
        }
    }
}
