package com.createbuilders.cbdialogue.client;

import com.createbuilders.cbdialogue.net.Payloads;

/** Packet entry points (run on the client main thread). */
public final class ClientHandlers {
    private ClientHandlers() {}

    public static void show(Payloads.Show p) {
        DialogueClient.show(p.session(), p.view());
    }

    public static void close(Payloads.Close p) {
        DialogueClient.close(p.session(), p.message());
    }

    public static void notice(Payloads.Notice p) {
        DialogueClient.notice(p.session(), p.text());
    }
}
