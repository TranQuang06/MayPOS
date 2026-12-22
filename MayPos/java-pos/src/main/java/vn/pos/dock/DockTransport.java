package vn.pos.dock;

import com.fasterxml.jackson.databind.JsonNode;
import vn.pos.api.SupabaseClient;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Typed POS-only access; no session, device fetch/report, or generic RPC escape hatch. */
public interface DockTransport {
    enum Op { CAP, CALL, STOP }
    CompletableFuture<JsonNode> cards();
    CompletableFuture<JsonNode> receipt(UUID commandId);
    CompletableFuture<JsonNode> submit(UUID commandId, int cardId, Op op, UUID billId);
    CompletableFuture<JsonNode> confirmCard(int cardId, UUID expectedCapId);
    CompletableFuture<JsonNode> resetCards(UUID expected1, UUID expected2, UUID commandId);
    long sessionGeneration();
    boolean isLoggedIn();
    String currentEmail();

    static DockTransport authenticated(SupabaseClient client) {
        return new DockTransport() {
            public CompletableFuture<JsonNode> cards() { return client.dockCards(); }
            public CompletableFuture<JsonNode> receipt(UUID id) { return client.dockCommand(id); }
            public CompletableFuture<JsonNode> submit(UUID id, int card, Op op, UUID bill) {
                return client.submitDockCommand(id, card, op, bill);
            }
            public CompletableFuture<JsonNode> confirmCard(int card, UUID cap) { return client.confirmDockCard(card, cap); }
            public CompletableFuture<JsonNode> resetCards(UUID first, UUID second, UUID id) {
                return client.resetDockCards(first, second, id);
            }
            public long sessionGeneration() { return client.sessionGeneration(); }
            public boolean isLoggedIn() { return client.isLoggedIn(); }
            public String currentEmail() { return client.currentEmail(); }
        };
    }
}
